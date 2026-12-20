package com.ldj.common.utlis.impl;

import com.ldj.common.utlis.BillParser;
import com.ldj.common.utlis.BillTransferDetector;
import com.ldj.common.utlis.CardLast4Utils;
import com.ldj.pojo.Txn;
import com.opencsv.CSVReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CSV 账单解析器：兼容「系统标准 4 列 CSV」与「支付宝 / 微信官方导出原始 CSV」。
 *
 * <p>平台官方导出的 CSV 与标准 CSV 有三处不同，本解析器逐一兼容：</p>
 * <ol>
 *   <li><b>表头不在第一行</b>：官方文件前面有一段说明文字（导出人、时间范围、共 N 笔），
 *       因此改为「扫描前 40 行、自动定位表头行」，找不到表头才报错；</li>
 *   <li><b>金额带货币符号</b>：如 {@code ¥36.50}，解析前清洗 ¥ ￥ , 空格；</li>
 *   <li><b>收支列表头叫「收/支」且存在「不计收支」</b>：识别该列，遇到「不计收支」
 *       （转账、理财申购/赎回等中性交易）直接跳过，避免污染收支统计；</li>
 *   <li><b>列名重复陷阱</b>：官方文件里「交易对方」和「对方账号」都含「对方」，
 *       定位交易对方列时排除含 账号/账户/单号 的列。</li>
 * </ol>
 */
@Slf4j
@Component
public class CsvBillParseImpl implements BillParser {

    /** 表头最多向下扫描的行数（官方导出说明段通常 10~20 行） */
    private static final int HEADER_SCAN_LIMIT = 40;

    @Override
    public boolean support(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(".csv");
    }

    @Override
    public List<Txn> parse(InputStream inputStream) {
        List<Txn> txns = new ArrayList<>();
        byte[] bytes;
        try {
            bytes = inputStream.readAllBytes();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        // 支付宝官方导出的 CSV 是 GBK 编码，系统模板/微信导出是 UTF-8（含 BOM），这里自动识别
        Charset charset = detectCharset(bytes);
        try (CSVReader reader = new CSVReader(new InputStreamReader(new ByteArrayInputStream(bytes), charset))) {
            String[] row;
            // {time, merchant, amount, direction, type, category, item, payMethod}，缺失列为 -1
            int[] col = null;
            int scanned = 0;
            int transferSkipped = 0;
            while ((row = reader.readNext()) != null) {
                if (col == null) {
                    col = detectHeader(row);
                    if (col == null) {
                        if (++scanned > HEADER_SCAN_LIMIT) {
                            throw new RuntimeException("查找不到表格数据：前 " + HEADER_SCAN_LIMIT
                                    + " 行内未找到包含「交易时间/交易对方/金额/收支方向」的表头行");
                        }
                        continue;   // 跳过官方导出文件顶部的说明行
                    }
                    continue;
                }

                if (row.length <= Math.max(col[1], Math.max(col[2], col[3]))) {
                    continue;
                }
                String amountStr = cleanAmount(row[col[2]]);
                if (amountStr.isEmpty()) {
                    continue;
                }
                String direction = normalizeDirection(row[col[3]]);
                if (direction == null) {
                    continue;   // 「不计收支」中性交易，跳过
                }
                // 内部划转（信用卡还款等）不计收支：避免与信用卡账单里的消费重复统计
                String typeText = cellAt(row, col[4]);
                String categoryText = cellAt(row, col[5]);
                String itemText = cellAt(row, col[6]);
                if (BillTransferDetector.isInternalTransfer(typeText, categoryText, itemText)) {
                    transferSkipped++;
                    continue;
                }
                try {
                    Txn txn = new Txn();
                    txn.setRecordType("CSV_ROW");
                    txn.setCounterpartyEnc(cleanCell(row[col[1]]));
                    // 商品说明/摘要：优先展示与分类，缺失时为空串
                    txn.setSummary(cellAt(row, col[6]));
                    txn.setAmount(new BigDecimal(amountStr));
                    txn.setDirection(direction);
                    txn.setTxnTypeRaw(typeText.isEmpty() ? categoryText : typeText);
                    // 卡尾号：优先取支付方式/收付款方式中的 (1234)，供跨源判重使用
                    txn.setCardLast4(CardLast4Utils.extractLast4(cellAt(row, col[7])));
                    txn.setTempRawRecord(Arrays.toString(row).replace("[", "").replace("]", ""));
                    if (col[0] >= 0 && col[0] < row.length) {
                        txn.setTxnTime(parseTime(row[col[0]]));
                    }
                    txns.add(txn);
                } catch (Exception e) {
                    log.warn("[CSV] 跳过无法解析的账单行：{}", e.getMessage());
                }
            }
            if (col == null) {
                throw new RuntimeException("查找不到表格数据：文件为空或没有表头行");
            }
            if (transferSkipped > 0) {
                log.info("[CSV] 跳过内部划转（信用卡还款等）{} 条", transferSkipped);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return txns;
    }

    /** 取指定列单元格（下标 -1 或越界返回空串） */
    private String cellAt(String[] row, int index) {
        if (index < 0 || index >= row.length) {
            return "";
        }
        return cleanCell(row[index]);
    }

    /**
     * 判断一行是否为表头并返回各列下标；不是表头返回 null。
     * 要求同时具备 时间 / 交易对方 / 金额 / 收支方向 四列；
     * 可选列 {交易类型, 交易分类, 商品说明, 支付方式} 缺失时记为 -1。
     */
    private int[] detectHeader(String[] row) {
        int time = -1, merchant = -1, amount = -1, direction = -1;
        int type = -1, category = -1, item = -1, payMethod = -1;
        for (int i = 0; i < row.length; i++) {
            String h = cleanCell(row[i]);
            if (h.isEmpty()) {
                continue;
            }
            if (time == -1 && (h.contains("交易时间") || h.contains("付款时间")
                    || h.equals("时间") || h.contains("日期"))) {
                time = i;
            }
            if (merchant == -1 && (h.contains("交易对方") || h.contains("商户") || h.contains("收款方")
                    || h.equals("对方"))
                    && !h.contains("账号") && !h.contains("账户") && !h.contains("单号")) {
                merchant = i;
            }
            if (amount == -1 && (h.contains("金额") || h.contains("发生额")) && !h.contains("余额")) {
                amount = i;
            }
            if (direction == -1 && (h.contains("收/支") || h.contains("收支") || h.contains("方向"))) {
                direction = i;
            }
            if (type == -1 && h.contains("交易类型")) {
                type = i;
            }
            if (category == -1 && h.contains("交易分类")) {
                category = i;
            }
            if (item == -1 && (h.contains("商品说明") || h.equals("商品") || h.contains("摘要"))) {
                item = i;
            }
            if (payMethod == -1 && (h.contains("支付方式") || h.contains("收/付款方式")
                    || h.contains("收付款方式") || h.contains("付款方式"))) {
                payMethod = i;
            }
        }
        if (time == -1 || merchant == -1 || amount == -1 || direction == -1) {
            return null;
        }
        return new int[]{time, merchant, amount, direction, type, category, item, payMethod};
    }

    /**
     * 字符集识别：带 BOM 或整体合法 UTF-8 的按 UTF-8 读，否则按 GBK 读
     * （支付宝官方导出的 CSV 为 GBK 编码）。
     */
    private Charset detectCharset(byte[] data) {
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF
                && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return StandardCharsets.UTF_8;
        }
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data));
            return StandardCharsets.UTF_8;
        } catch (Exception e) {
            return Charset.forName("GBK");
        }
    }

    /** 清洗单元格：去 BOM、首尾空白、两端引号。 */
    private String cleanCell(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\uFEFF", "").trim().replaceAll("^\"|\"$", "").trim();
    }

    /** 金额清洗：去货币符号、千分位逗号、空白。 */
    private String cleanAmount(String s) {
        String v = cleanCell(s);
        return v.replace("¥", "").replace("￥", "").replace(",", "")
                .replace("，", "").replace(" ", "");
    }

    /**
     * 收支方向规范化，返回 INCOME / EXPENSE；返回 null 表示该行应跳过（不计收支）。
     * 支持中文（支出/收入/支/收）、英文（EXPENSE/INCOME）等常见写法；空值默认按支出处理。
     */
    private String normalizeDirection(String raw) {
        if (raw == null) {
            return "EXPENSE";
        }
        String v = raw.trim().toUpperCase();
        if (v.isEmpty()) {
            return "EXPENSE";
        }
        // 中性交易（微信/支付宝官方账单中的「不计收支」、微信占位符「/」：零钱提现、理财申购等）
        if (v.equals("/") || v.equals("／") || v.contains("不计") || v.contains("中性")) {
            return null;
        }
        // 收入类关键词
        if (v.contains("收入") || v.contains("入账") || v.contains("收款")
                || v.equals("收") || v.equals("INCOME") || v.equals("IN")
                || v.equals("CREDIT") || v.contains("进账")) {
            return "INCOME";
        }
        // 支出类关键词
        if (v.contains("支出") || v.contains("消费") || v.contains("付款")
                || v.contains("扣款") || v.equals("支") || v.equals("EXPENSE")
                || v.equals("OUT") || v.equals("DEBIT") || v.contains("出账")) {
            return "EXPENSE";
        }
        // 兜底：默认支出
        return "EXPENSE";
    }

    /**
     * 宽容解析交易时间：官方导出通常是 yyyy-MM-dd HH:mm:ss，也兼容到分钟、斜杠/点号分隔等写法。
     * 解析失败返回 null（不中断整批，由上层按异常行处理）。
     */
    private LocalDateTime parseTime(String raw) {
        if (raw == null) {
            return null;
        }
        String v = cleanCell(raw);
        if (v.isEmpty()) {
            return null;
        }
        String[] patterns = {
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd HH:mm",
                "yyyy/MM/dd HH:mm:ss",
                "yyyy/MM/dd HH:mm",
                "yyyy.MM.dd HH:mm:ss",
                "yyyy.MM.dd HH:mm",
                "yyyy-M-d HH:mm:ss",
                "yyyy/M/d HH:mm:ss",
        };
        for (String p : patterns) {
            try {
                return LocalDateTime.parse(v, DateTimeFormatter.ofPattern(p));
            } catch (Exception ignore) {
                // 尝试下一个格式
            }
        }
        return null;
    }
}
