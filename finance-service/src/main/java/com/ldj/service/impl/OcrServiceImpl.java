package com.ldj.service.impl;

import com.aliyun.ocr_api20210707.Client;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralStructureRequest;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralStructureResponse;
import com.ldj.common.exception.BusinessException;
import com.ldj.pojo.OcrConfidence;
import com.ldj.pojo.OcrStructuredField;
import com.ldj.pojo.Txn;
import com.ldj.service.OcrService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class OcrServiceImpl implements OcrService {

    private final Client client;
    private final ObjectMapper objectMapper;
    private final OcrFieldNormalizer ocrFieldNormalizer;
    private final OcrConfidenceValidator ocrConfidenceValidator;
    private final OcrLlmFallbackService ocrLlmFallbackService;

    @Override
    public Txn recognizeImage(InputStream inputStream) {
        try (inputStream) {
            byte[] imageBytes = inputStream.readAllBytes();

            // 使用「通用票证抽取」接口：结合读光 OCR + 通义千问大模型，
            // 针对长尾票据做关键 KV 抽取，能自动丢弃状态栏时间/UI 文案等噪音字段。
            RecognizeGeneralStructureRequest request = new RecognizeGeneralStructureRequest()
                    .setBody(new ByteArrayInputStream(imageBytes))
                    // ★ 显式指定要抽取的字段，大模型据此精准结构化，忽略无关噪音
                    .setKeys(List.of(
                            "商户名", "金额", "支付时间", "交易单号", "商品说明", "支付状态"
                    ));

            RecognizeGeneralStructureResponse response = client.recognizeGeneralStructure(request);

            // 该接口的返回体是结构化对象（非 JSON 字符串），整体序列化后交给归一化器解析
            String jsonData = objectMapper.writeValueAsString(response.getBody());
            return parseJsonToTxn(jsonData);
        } catch (Exception e) {
            throw new BusinessException("OCR 识别失败", e); // 自定义业务异常
        }
    }

    @Override
    public Txn parseJsonToTxn(String jsonData) {
        if (jsonData == null || jsonData.isBlank()) return null;

        try {
            // 1. 解析整个 JSON
            JsonNode root = objectMapper.readTree(jsonData);

            // ============ 第一层：规则归一化（别名映射表，零成本毫秒级） ============
            Txn txn = ocrFieldNormalizer.normalize(root);
            OcrConfidence confidence = ocrConfidenceValidator.validate(txn);
            txn.setOcrConfidence(confidence.getScore());

            // ============ 第二层：字段不可信 → LLM 兜底结构化 ============
            if (!confidence.isReliable()) {
                log.info("[OCR] 规则归一化可信度不足({})，触发 LLM 兜底结构化", confidence.getScore());
                Optional<OcrStructuredField> fallback = ocrLlmFallbackService.structure(jsonData);
                if (fallback.isPresent()) {
                    mergeLlmResult(txn, fallback.get());
                    confidence = ocrConfidenceValidator.validate(txn);
                    txn.setOcrConfidence(confidence.getScore());
                    txn.setClassifySource("OCR_LLM"); // 溯源标记：经 LLM 兜底
                }
            }

            // ============ 第三层：仍不可信 → 标记待人工复核 ============
            txn.setOcrSuspiciousFields(writeSuspiciousFields(confidence));
            if (!confidence.isReliable()) {
                txn.setStatus("PENDING_REVIEW");
                log.warn("[OCR] 三层兜底后仍不可信，标记待人工复核：{}", confidence.getSummary());
            } else {
                log.info("[OCR] {}", confidence.getSummary());
            }

            return txn;

        } catch (Exception e) {
            log.error("解析 OCR JSON 失败", e);
            return null;
        }
    }

    /**
     * 用 LLM 兜底结果覆盖 Txn 中的缺失/可疑字段（只补空值，不覆盖已有可信值）。
     */
    private void mergeLlmResult(Txn txn, OcrStructuredField field) {
        if (isBlank(txn.getCounterpartyEnc()) && !isBlank(field.getMerchant())) {
            txn.setCounterpartyEnc(field.getMerchant());
        }
        if (txn.getAmount() == null && !isBlank(field.getAmount())) {
            setAmountFromString(txn, field.getAmount());
        }
        if (txn.getTxnTime() == null && !isBlank(field.getPaymentTime())) {
            txn.setTxnTime(parseTime(field.getPaymentTime()));
        }
        if (isBlank(txn.getSummary()) && !isBlank(field.getSummary())) {
            txn.setSummary(field.getSummary());
        }
        if (isBlank(txn.getDirection()) && !isBlank(field.getDirection())) {
            txn.setDirection(field.getDirection());
        }
    }

    private void setAmountFromString(Txn txn, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        if (txn.getDirection() == null || txn.getDirection().isBlank()) {
            if (raw.startsWith("-")) {
                txn.setDirection("EXPENSE");
            } else if (raw.startsWith("+")) {
                txn.setDirection("INCOME");
            } else {
                txn.setDirection("EXPENSE");
            }
        }
        String cleaned = raw.replace(",", "").replace("¥", "").replace("￥", "")
                .replace("$", "").replace("-", "").replace("+", "").trim();
        try {
            BigDecimal amount = new BigDecimal(cleaned);
            if (amount.compareTo(BigDecimal.ZERO) > 0) {
                txn.setAmount(amount.setScale(2, java.math.RoundingMode.HALF_UP));
            }
        } catch (NumberFormatException e) {
            log.warn("[OCR-LLM兜底] 金额无法解析：{}", raw);
        }
    }

    private String writeSuspiciousFields(OcrConfidence confidence) {
        try {
            if (confidence == null || confidence.getSuspiciousFields() == null
                    || confidence.getSuspiciousFields().isEmpty()) {
                return "[]";
            }
            return objectMapper.writeValueAsString(confidence.getSuspiciousFields().keySet());
        } catch (Exception e) {
            return "[]";
        }
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    @Override
    public LocalDateTime parseTime(String value) {
        // 统一委托 OcrFieldNormalizer 的宽松解析器，规则归一化与 LLM 兜底行为一致
        return OcrFieldNormalizer.parseTime(value);
    }
}
