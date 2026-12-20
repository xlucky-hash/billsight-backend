package com.ldj.service.aliPay;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.request.AlipayDataDataserviceBillDownloadurlQueryRequest;
import com.alipay.api.response.AlipayDataDataserviceBillDownloadurlQueryResponse;
import com.ldj.common.config.AlipayProperties;
import com.ldj.common.config.RpaProperties;
import com.ldj.pojo.FetchContext;
import com.ldj.pojo.Txn;
import com.ldj.service.BillSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 支付宝账单数据源（沙箱真接 + Mock 兜底）。
 *
 * <p>唯一入口 sourceType=ALIPAY，策略：</p>
 * <ol>
 *   <li>已启用且配置沙箱密钥 → 调 alipay-sdk-java 真接账单下载接口；</li>
 *   <li>未启用/未配置/真接失败 → 降级 Mock 模拟数据。</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlipayBillSource implements BillSource {

    private final AlipayProperties alipayProperties;
    private final AliPayCsvParser alipayCsvParser; // 支付宝账单专用解析器
    private final RpaProperties rpaProperties;

    @Override
    public String sourceType() {
        return "ALIPAY";
    }

    @Override
    public List<Txn> fetch(FetchContext context) {
        // 1. 优先走 RPA 通道（宿主机常驻服务，扫码爬取支付宝网页版真实账单）
        if (rpaProperties.isEnabled() && !isBlank(rpaProperties.getBaseUrl())) {
            try {
                List<Txn> txns = fetchViaRpa(context);
                if (txns != null && !txns.isEmpty()) {
                    log.info("[支付宝] RPA 通道拉取成功，{} 笔，走完整闭环", txns.size());
                    return txns;
                }
                log.warn("[支付宝] RPA 通道返回空账单，降级到沙箱/Mock");
            } catch (Exception e) {
                log.warn("[支付宝] RPA 通道调用失败（{}），降级到沙箱/Mock", e.getMessage());
            }
        }

        // 2. 沙箱真接 / Mock 兜底（保留原有逻辑）
        if (!alipayProperties.isEnabled()
                || isBlank(alipayProperties.getAppId())
                || isBlank(alipayProperties.getPrivateKey())) {
            log.info("[支付宝] 沙箱未启用/未配置密钥，使用 Mock 模拟数据");
            return MockBillSourceSupport.mockAlipay();
        }

        try {
            return fetchReal(context);
        } catch (Exception e) {
            log.warn("[支付宝] 沙箱真实调用失败（{}），降级到 Mock 模拟数据", e.getMessage());
            return MockBillSourceSupport.mockAlipay();
        }
    }

    /**
     * 走 RPA 通道：调宿主机常驻服务 → 扫码爬取 → 拿 CSV 文本 → 复用支付宝 CSV 解析器。
     *
     * <p>请求体 JSON：{@code {"source":"ALIPAY","userId":3,"start":"yyyy-MM-dd","end":"yyyy-MM-dd"}}
     * 响应体 JSON：{@code {"success":true,"count":N,"csv":"交易时间,交易对方,..."}}
     * 鉴权：请求头 {@code X-RPA-KEY} 携带共享密钥。</p>
     *
     * <p>userId 为当前登录用户 ID（多租户隔离），随请求传给 RPA，
     * 供 RPA 侧实时签发归属该用户的 token，避免使用写死的固定 token。</p>
     */
    private List<Txn> fetchViaRpa(FetchContext context) throws Exception {
        String start = context.getBegin() == null
                ? java.time.LocalDate.now().minusDays(7).toString()
                : context.getBegin().toLocalDate().toString();
        String end = context.getEnd() == null
                ? java.time.LocalDate.now().toString()
                : context.getEnd().toLocalDate().toString();

        Integer userId = context.getUserId();
        String body = String.format(
                "{\"source\":\"ALIPAY\",\"userId\":%s,\"start\":\"%s\",\"end\":\"%s\"}",
                userId == null ? "null" : userId, start, end);

        HttpURLConnection conn = (HttpURLConnection) new URL(
                rpaProperties.getBaseUrl() + "/api/rpa/fetch").openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(rpaProperties.getTimeoutMs());
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        if (!isBlank(rpaProperties.getSharedKey())) {
            conn.setRequestProperty("X-RPA-KEY", rpaProperties.getSharedKey());
        }

        try (OutputStream out = conn.getOutputStream()) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String respBody = readAll(in == null ? conn.getInputStream() : in);
        conn.disconnect();

        if (code != 200) {
            throw new IOException("RPA 服务返回 HTTP " + code + "：" + respBody);
        }

        // 解析 JSON 里的 csv 字段（用 Jackson 3，与项目统一）
        JsonNode root = new ObjectMapper().readTree(respBody);
        boolean success = root.path("success").asBoolean(false);
        if (!success) {
            throw new IOException("RPA 服务返回失败：" + respBody);
        }
        String csv = root.path("csv").asText("");
        if (csv.isBlank()) {
            return java.util.Collections.emptyList();
        }

        log.info("[支付宝] RPA 返回 CSV，长度={}，开始解析", csv.length());
        try (InputStream csvIn = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))) {
            return alipayCsvParser.parse(csvIn);
        }
    }

    private String readAll(InputStream in) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    /** 真实调用：拿下载链接 → 下载 zip → 解压 CSV → 解析成 Txn */
    private List<Txn> fetchReal(FetchContext context) throws Exception {
        // 1. 构建 SDK 客户端（gateway/appId/私钥/支付宝公钥均来自 AlipayProperties）
        AlipayClient client = new DefaultAlipayClient(
                alipayProperties.getGateway(),
                alipayProperties.getAppId(),
                alipayProperties.getPrivateKey(),
                "json",                    // format
                "UTF-8",                   // charset
                alipayProperties.getAlipayPublicKey(),
                "RSA2"                     // signType
        );

        // 2. 请求账单下载地址（bill_type=trade 交易账单，bill_date 用 context 或默认前一天）
        AlipayDataDataserviceBillDownloadurlQueryRequest request =
                new AlipayDataDataserviceBillDownloadurlQueryRequest();
        String billDate = context.getBegin() == null
                ? java.time.LocalDate.now().minusDays(1).toString()
                : context.getBegin().toLocalDate().toString();
        request.setBizContent("{\"bill_type\":\"trade\",\"bill_date\":\"" + billDate + "\"}");

        AlipayDataDataserviceBillDownloadurlQueryResponse response =
                client.execute(request);

        // 3. 判断业务是否成功（code=10000 为成功）
        if (response == null || !response.isSuccess()) {
            String subMsg = response == null ? "无响应" : response.getSubMsg();
            throw new AlipayApiException("支付宝账单下载接口调用失败：" + subMsg);
        }

        String downloadUrl = response.getBillDownloadUrl();
        if (downloadUrl == null || downloadUrl.isBlank()) {
            throw new AlipayApiException("支付宝返回的账单下载地址为空（可能该日期无账单）");
        }

        log.info("[支付宝] 获取到账单下载地址，开始下载（billDate={}）", billDate);

        // 4. 下载 zip（账单下载链接 30 秒有效，需立即下载）
        byte[] zipBytes = download(downloadUrl);

        // 4.0 调试：打印下载内容的长度与前 16 字节 hex，便于定位"下载到的是什么"
        log.info("[支付宝] 下载完成，字节长度={}，前16字节hex={}", zipBytes == null ? -1 : zipBytes.length, hexPrefix(zipBytes, 16));

        // 4.1 校验下载内容是否为合法 zip（支付宝在"无账单/链接过期"时会返回 JSON 错误体而非 zip）
        if (!isZip(zipBytes)) {
            String preview = previewText(zipBytes);
            log.error("[支付宝] 下载内容不是合法 zip，前 500 字符：{}", preview);
            throw new AlipayApiException("账单下载内容不是 zip 文件（可能是该日期无账单或下载链接过期）：" + preview);
        }

        // 5. 解压 zip，取出里面的 CSV
        byte[] csvBytes = unzipFirstCsv(zipBytes);

        // 6. 交给支付宝专用 CSV 解析器
        try (InputStream in = new ByteArrayInputStream(csvBytes)) {
            List<Txn> txns = alipayCsvParser.parse(in);
            log.info("[支付宝] 真实拉取账单 {} 笔，走完整闭环", txns.size());
            return txns;
        } catch (IOException e) {
            throw new AlipayApiException("支付宝账单 CSV 解析失败", e);
        }
    }

    /** 用 HttpURLConnection 下载账单文件（支付宝下载地址对请求头无特殊要求，GET 即可） */
    private byte[] download(String urlStr) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(15000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Charset", "UTF-8");
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            conn.disconnect();
        }
    }

    /** 判断字节流是否为合法 zip（zip 魔数 PK\x03\x04，空 zip 为 PK\x05\x06） */
    private boolean isZip(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        int b0 = bytes[0] & 0xFF;
        int b1 = bytes[1] & 0xFF;
        return b0 == 0x50 && b1 == 0x4B; // 'P' 'K'
    }

    /** 将下载内容转成文本预览（非 zip 时用于定位支付宝返回的错误信息）。
     *  支付宝返回的错误体可能是 UTF-8 或 GBK 中文，需宽松解码、永不抛异常。 */
    private String previewText(byte[] bytes) {
        if (bytes == null) {
            return "<空>";
        }
        int len = Math.min(bytes.length, 500);
        byte[] slice = java.util.Arrays.copyOf(bytes, len);

        // 1. 优先按 UTF-8 宽松解码（非法字节用替换符，不抛异常）
        String s = decode(slice, java.nio.charset.StandardCharsets.UTF_8);
        if (s.indexOf('\uFFFD') < 0) {
            return s;
        }
        // 2. 有替换符说明可能不是 UTF-8，降级尝试 GBK（支付宝错误页常见）
        String gbk = decode(slice, java.nio.charset.Charset.forName("GBK"));
        if (gbk.indexOf('\uFFFD') < 0) {
            return gbk;
        }
        // 3. 兜底：Latin-1 永远可解，保证能看出原始字节形态
        return new String(slice, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private String decode(byte[] bytes, java.nio.charset.Charset charset) {
        java.nio.charset.CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        try {
            return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (Exception e) {
            return new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        }
    }

    /** 从 zip 里取出第一个 .csv 文件的内容 */
    private byte[] unzipFirstCsv(byte[] zipBytes) throws IOException {
        List<String> entryNames = new java.util.ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryNames.add(entry.getName());
                if (!entry.isDirectory() && entry.getName().toLowerCase().endsWith(".csv")) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = zis.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                }
            }
        }
        throw new IOException("账单压缩包中未找到 CSV 文件，实际条目：" + entryNames);
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** 打印字节数组前 n 字节的十六进制（用于调试下载内容类型） */
    private String hexPrefix(byte[] bytes, int n) {
        if (bytes == null) {
            return "<null>";
        }
        int len = Math.min(bytes.length, n);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) {
            sb.append(String.format("%02X ", bytes[i] & 0xFF));
        }
        return sb.toString().trim();
    }
}
