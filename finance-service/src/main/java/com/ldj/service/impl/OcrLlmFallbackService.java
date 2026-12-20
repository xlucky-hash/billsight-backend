package com.ldj.service.impl;

import com.ldj.pojo.OcrStructuredField;
import com.ldj.service.LlmService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * OCR 结果 LLM 兜底结构化服务（三层降级管线的第二层）。
 *
 * 当规则归一化后字段不完整/不可信时，把 OCR 原始 JSON 交给大模型，
 * 由大模型「理解字段语义」后规整成标准字段。仅作兜底，不参与正常路径。
 *
 * 复用 {@link LlmService#generateInsight(String)} 通道（直接传 prompt、返回自由文本），
 * 避免与分类白名单逻辑耦合。LLM 返回后做严格的 JSON 反序列化 + 字段合法性校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OcrLlmFallbackService {

    private final LlmService llmService;
    private final ObjectMapper objectMapper;

    /**
     * 让 LLM 把 OCR 原始 JSON 规整成标准字段。
     *
     * @param ocrRawJson OCR 原始返回的完整 JSON 字符串
     * @return 规整后的标准字段；LLM 失败/输出非法时返回 empty
     */
    public Optional<OcrStructuredField> structure(String ocrRawJson) {
        String prompt = buildPrompt(ocrRawJson);

        Optional<String> content = llmService.generateInsight(prompt);
        if (content.isEmpty()) {
            log.warn("[OCR-LLM兜底] 大模型调用失败或熔断，返回 empty");
            return Optional.empty();
        }

        String raw = content.get().trim();
        // 1. 提取 JSON 片段（LLM 可能返回 ```json ... ``` 包裹）
        String json = extractJson(raw);
        if (json == null) {
            log.warn("[OCR-LLM兜底] 大模型返回内容不含可解析 JSON：{}", raw);
            return Optional.empty();
        }

        // 2. 反序列化
        try {
            OcrStructuredField field = objectMapper.readValue(json, OcrStructuredField.class);
            if (isAllEmpty(field)) {
                log.warn("[OCR-LLM兜底] 大模型返回字段全为空，视为无效");
                return Optional.empty();
            }
            log.info("[OCR-LLM兜底] 大模型结构化成功：merchant={}, amount={}, time={}",
                    field.getMerchant(), field.getAmount(), field.getPaymentTime());
            return Optional.of(field);
        } catch (Exception e) {
            log.warn("[OCR-LLM兜底] 大模型返回 JSON 无法解析：{}，原因：{}", raw, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 从 LLM 返回文本中提取 JSON 片段，兼容 ```json ... ``` 包裹、前后多余文字。
     */
    private String extractJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        // 优先处理 ```json 代码块
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start == -1 || end == -1 || start > end) {
            return null;
        }
        return raw.substring(start, end + 1);
    }

    private boolean isAllEmpty(OcrStructuredField field) {
        return isBlank(field.getMerchant())
                && isBlank(field.getAmount())
                && isBlank(field.getPaymentTime())
                && isBlank(field.getOrderNo())
                && isBlank(field.getSummary())
                && isBlank(field.getDirection());
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private String buildPrompt(String ocrRawJson) {
        return "你是一个账单 OCR 结果结构化助手。下面是一段账单 OCR 识别返回的原始 JSON 数据，" +
                "里面的字段名和结构可能不规范、字段可能缺失或有脏数据。" +
                "请从中提取并规整出标准字段，只返回一个 JSON 对象，不要返回任何其他文字或解释。" +
                "JSON 格式如下：{\"merchant\":\"商户名\",\"amount\":\"金额(纯数字,如35.00)\"," +
                "\"paymentTime\":\"支付时间(yyyy-MM-dd HH:mm:ss)\",\"orderNo\":\"交易单号\"," +
                "\"summary\":\"商品说明\",\"direction\":\"INCOME或EXPENSE\"}。" +
                "规则：无法确定的字段值填空字符串\"\"，不要编造；" +
                "明显是提示文案(如'可在支持的商户扫码退款')的字段忽略不计；" +
                "金额字段请只保留数字和小数点。\n\nOCR 原始数据：" + ocrRawJson;
    }
}
