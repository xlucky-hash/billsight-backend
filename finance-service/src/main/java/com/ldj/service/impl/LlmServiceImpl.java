package com.ldj.service.impl;

import com.ldj.service.LlmCircuitBreaker;
import com.ldj.service.LlmService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

@Slf4j
@Service
public class LlmServiceImpl implements LlmService {

    @Value("${llm.api-key}")
    private String apiKey;

    @Value("${llm.api-url}")
    private String apiUrl;

    @Value("${llm.model-name}")
    private String modelName;

    /** 最大重试次数（首次 + 重试 2 次 = 共 3 次请求） */
    private static final int MAX_RETRY = 2;

    /** 重试指数退避基础间隔（毫秒）：500 -> 1000 */
    private static final long BASE_BACKOFF_MS = 500;

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LlmCircuitBreaker circuitBreaker;

    /** 流式请求专用 HttpClient（读超时放宽，支持 SSE 长连接） */
    private final HttpClient streamingHttpClient;

    public LlmServiceImpl(LlmCircuitBreaker circuitBreaker)
    {
        this.circuitBreaker = circuitBreaker;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(8));

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();

        this.streamingHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public Optional<String> classify(String merchant, String summary) {
        String text = "商户: " + (merchant == null ? "" : merchant) + ", 摘要: " + (summary == null ? "" : summary);
        log.info("触发大模型兜底，待分类文本: {}", text);

        // 0. 熔断 / 限流预检：不允许发起则直接降级
        if (!circuitBreaker.allowRequest()) {
            log.warn("[LLM] 熔断或限流生效，跳过真实调用，直接降级");
            return Optional.empty();
        }

        String prompt = String.format(
                "你是一个账单分类助手。请根据以下交易信息，从[餐饮, 交通, 购物, 娱乐, 生活缴费, 其他支出, 其他收入, 工资, 月薪, 奖金, 理财, 基金收益, 股票收益]中选择一个最合适的分类。\n" +
                        "要求：只返回一个分类名称，不要返回任何标点符号或其他废话。\n" +
                        "交易信息：%s", text);

        // 1. 带指数退避的重试循环
        for (int attempt = 0; attempt <= MAX_RETRY; attempt++) {
            try {
                String response = doRequest(prompt);
                String category = parseContentFromJson(response);

                // 成功：重置熔断器并返回
                circuitBreaker.onSuccess();
                return Optional.of(category);

            } catch (Exception e) {
                // 上报失败，熔断器累计失败次数
                circuitBreaker.onFailure();

                // 熔断器已打开则不再重试，直接降级
                if (circuitBreaker.isOpen()) {
                    log.warn("[LLM] 熔断器已打开，中止重试，触发降级");
                    break;
                }

                if (attempt < MAX_RETRY) {
                    long backoffMs = BASE_BACKOFF_MS * (1L << attempt);
                    log.warn("[LLM] 第 {} 次调用失败（{}），{} ms 后重试", attempt + 1, e.getMessage(), backoffMs);
                    sleepQuietly(backoffMs);
                } else {
                    log.warn("[LLM] 重试 {} 次后仍失败，触发降级: {}", MAX_RETRY, e.getMessage());
                }
            }
        }

        return Optional.empty();
    }

    /**
     * 真正发起一次 HTTP 请求，抽取成方法便于重试复用。
     */
    private String doRequest(String prompt) {
        Map<String, Object> requestBody = Map.of(
                "model", modelName,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "temperature", 0.1
        );

        return restClient.post()
                .uri(apiUrl)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .body(requestBody)
                .retrieve()
                .body(String.class);
    }

    /**
     * 静默睡眠，中断时恢复线程中断标志。
     */
    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Optional<String> generateInsight(String prompt) {
        log.info("触发大模型生成消费洞察，prompt 长度: {}", prompt == null ? 0 : prompt.length());

        // 0. 熔断 / 限流预检：不允许发起则直接降级
        if (!circuitBreaker.allowRequest()) {
            log.warn("[LLM] 熔断或限流生效，跳过真实调用，消费洞察直接降级");
            return Optional.empty();
        }

        // 1. 带指数退避的重试循环
        for (int attempt = 0; attempt <= MAX_RETRY; attempt++) {
            try {
                String response = doRequest(prompt);
                // 与 classify 不同：这里直接取 content 原文，不做分类词白名单校验
                String content = extractContent(response);

                circuitBreaker.onSuccess();
                return Optional.of(content);

            } catch (Exception e) {
                circuitBreaker.onFailure();

                if (circuitBreaker.isOpen()) {
                    log.warn("[LLM] 熔断器已打开，中止重试，消费洞察降级");
                    break;
                }

                if (attempt < MAX_RETRY) {
                    long backoffMs = BASE_BACKOFF_MS * (1L << attempt);
                    log.warn("[LLM] 洞察第 {} 次调用失败（{}），{} ms 后重试", attempt + 1, e.getMessage(), backoffMs);
                    sleepQuietly(backoffMs);
                } else {
                    log.warn("[LLM] 洞察重试 {} 次后仍失败，触发降级: {}", MAX_RETRY, e.getMessage());
                }
            }
        }

        return Optional.empty();
    }

    /**
     * 从大模型 JSON 响应中提取 content 文本（不做任何业务校验，用于自由文本生成场景）。
     */
    private String extractContent(String json) {
        JsonNode rootNode = objectMapper.readTree(json);
        JsonNode choicesNode = rootNode.path("choices");

        if (!choicesNode.isArray() || choicesNode.isEmpty()) {
            throw new RuntimeException("大模型返回的 JSON 中缺少有效的 choices 数组");
        }

        String rawContent = choicesNode.get(0).path("message").path("content").asText().trim();
        log.info("大模型洞察原始返回内容: [{}]", rawContent);

        if (rawContent.isEmpty()) {
            throw new RuntimeException("大模型返回的 content 为空");
        }
        return rawContent;
    }

    @Override
    public Optional<String> streamInsight(String prompt, Consumer<String> onChunk) {
        log.info("触发大模型流式生成消费洞察，prompt 长度: {}", prompt == null ? 0 : prompt.length());

        // 0. 熔断 / 限流预检
        if (!circuitBreaker.allowRequest()) {
            log.warn("[LLM] 熔断或限流生效，跳过真实调用，流式洞察直接降级");
            return Optional.empty();
        }

        StringBuilder full = new StringBuilder();
        try {
            // 1. 发起流式请求，逐行消费 SSE
            HttpRequest request = buildStreamRequest(prompt);
            HttpResponse<java.io.InputStream> response = streamingHttpClient.send(
                    request, HttpResponse.BodyHandlers.ofInputStream());

            int status = response.statusCode();
            if (status != 200) {
                log.warn("[LLM] 流式请求返回非 200 状态码: {}", status);
                circuitBreaker.onFailure();
                return Optional.empty();
            }

            // 2. 逐行读取 SSE，解析 data: {...} 中的 delta.content
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        continue;
                    }
                    // SSE 数据行：data: {...}，[DONE] 表示结束
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) {
                        break;
                    }
                    String delta = extractDelta(data);
                    if (delta != null && !delta.isEmpty()) {
                        full.append(delta);
                        onChunk.accept(delta);
                    }
                }
            }

            circuitBreaker.onSuccess();
            if (full.length() == 0) {
                log.warn("[LLM] 流式响应未产生任何内容");
                return Optional.empty();
            }
            return Optional.of(full.toString());

        } catch (Exception e) {
            circuitBreaker.onFailure();
            log.warn("[LLM] 流式洞察调用失败: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 构建 stream:true 的流式请求。
     */
    private HttpRequest buildStreamRequest(String prompt) {
        Map<String, Object> requestBody = Map.of(
                "model", modelName,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "temperature", 0.1,
                "stream", true
        );

        String json;
        try {
            json = objectMapper.writeValueAsString(requestBody);
        } catch (Exception e) {
            throw new RuntimeException("序列化流式请求体失败", e);
        }

        return HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
    }

    /**
     * 从单个 SSE data 块中提取增量文本 delta.content（兼容 OpenAI 协议的 choices[0].delta.content）。
     */
    private String extractDelta(String data) {
        try {
            JsonNode root = objectMapper.readTree(data);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return null;
            }
            JsonNode delta = choices.get(0).path("delta");
            JsonNode content = delta.path("content");
            if (content.isMissingNode() || content.isNull()) {
                return null;
            }
            return content.asText();
        } catch (Exception e) {
            // 单块解析失败不中断整个流
            return null;
        }
    }

    @Override
    public String parseContentFromJson(String json) {
        try {
            JsonNode rootNode = objectMapper.readTree(json);
            JsonNode choicesNode = rootNode.path("choices");

            // 4. 严格校验 choices 是否是数组且不为空，防止 NPE
            if (!choicesNode.isArray() || choicesNode.isEmpty()) {
                throw new RuntimeException("大模型返回的 JSON 中缺少有效的 choices 数组");
            }

            // 安全提取 content（哪怕 message 缺失也不会 NPE，会提取到空字符串）
            String rawContent = choicesNode.get(0).path("message").path("content").asText().trim();
            log.info("大模型原始返回内容: [{}]", rawContent);

            if (rawContent.isEmpty()) {
                throw new RuntimeException("大模型返回的 content 为空");
            }

            // 3. ★ 修复：数据清洗（先去标点空格，精确匹配，匹配不到再降级为 Other）
            // 去除所有标点符号和空白字符
            String cleaned = rawContent.replaceAll("[\\p{P}\\p{S}\\s]", "");

            // 优先精确匹配（处理带空格、带标点的情况）
            List<String> validCategories = List.of("餐饮", "交通", "购物", "娱乐", "生活缴费", "其他支出", "其他收入", "工资", "月薪", "奖金", "理财", "基金收益", "股票收益");
            if (validCategories.contains(cleaned)) {
                return cleaned;
            }

            // 精确匹配失败，退回包含匹配（仅用于容错，比如"分类是餐饮"）
            for (String validCat : validCategories) {
                if (cleaned.contains(validCat)) {
                    return validCat;
                }
            }

            // 模型胡说八道，返回了未知分类，我们把它当作格式错误抛出异常，交给外层兜底
            throw new RuntimeException("大模型返回了非法分类词: " + rawContent);

        } catch (Exception e) {
            // 将解析异常向上抛出，让 classify 的 catch 捕获并转为 Optional.empty()
            log.error("解析大模型 JSON 失败: {}", e.getMessage());
            throw new RuntimeException("大模型解析异常", e);
        }
    }
}
