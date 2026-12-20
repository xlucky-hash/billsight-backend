package com.ldj.service.impl;

import com.aliyun.ocr_api20210707.Client;
import com.aliyun.ocr_api20210707.models.RecognizeGeneralStructureRequest;
import com.ldj.common.exception.BusinessException;
import com.ldj.pojo.OcrStructuredField;
import com.ldj.pojo.Txn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OCR 识别异常路径单元测试。
 *
 * 覆盖「非账单图片 / 模糊截图 / 损坏或非法返回」等异常场景，验证系统：
 *   1) 第三方 OCR 调用失败时统一包装为 BusinessException("OCR 识别失败")，不向前端泄漏底层异常；
 *   2) 空文件 / 非法 JSON 等脏输入不产生脏数据（返回 null，由上层拒绝入库）；
 *   3) OCR 未识别到关键字段时不会直接当作正常账单入库，而是先 LLM 兜底、仍不可信则标记 PENDING_REVIEW 待人工复核。
 */
@ExtendWith(MockitoExtension.class)
class OcrServiceImplTest {

    @Mock
    private Client client;

    @Mock
    private OcrLlmFallbackService ocrLlmFallbackService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OcrFieldNormalizer normalizer = new OcrFieldNormalizer();
    private final OcrConfidenceValidator validator = new OcrConfidenceValidator();

    private OcrServiceImpl ocrService;

    @BeforeEach
    void setUp() {
        ocrService = new OcrServiceImpl(client, objectMapper, normalizer, validator, ocrLlmFallbackService);
    }

    private InputStream jsonStream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("异常1：上传非账单图片/损坏图片，OCR 服务抛异常 → 统一抛出 BusinessException(OCR 识别失败)")
    void recognizeImage_shouldWrapOcrClientException() throws Exception {
        when(client.recognizeGeneralStructure(any(RecognizeGeneralStructureRequest.class)))
                .thenThrow(new RuntimeException("InvalidImage.UnsupportedImageFormat"));

        assertThatThrownBy(() -> ocrService.recognizeImage(jsonStream("fake-binary")))
                .isInstanceOf(BusinessException.class)
                .hasMessage("OCR 识别失败")
                .hasCauseInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("异常2：空文件上传，OCR 无返回 → 抛出 BusinessException(OCR 识别失败)，不产生空账单")
    void recognizeImage_shouldRejectEmptyInput() throws Exception {
        when(client.recognizeGeneralStructure(any(RecognizeGeneralStructureRequest.class)))
                .thenReturn(null);

        assertThatThrownBy(() -> ocrService.recognizeImage(new ByteArrayInputStream(new byte[0])))
                .isInstanceOf(BusinessException.class)
                .hasMessage("OCR 识别失败");
    }

    @Test
    @DisplayName("异常3：OCR 返回非法/残缺 JSON → parseJsonToTxn 返回 null，不生成脏数据")
    void parseJsonToTxn_shouldReturnNull_whenJsonMalformed() {
        assertThat(ocrService.parseJsonToTxn("{\"data\":{\"content\": 图片模糊")).isNull();
        assertThat(ocrService.parseJsonToTxn("not-a-json")).isNull();
        assertThat(ocrService.parseJsonToTxn("   ")).isNull();
        assertThat(ocrService.parseJsonToTxn(null)).isNull();
        verify(ocrLlmFallbackService, never()).structure(anyString());
    }

    @Test
    @DisplayName("异常4：非账单图片/极度模糊截图（无金额、无商户、无时间）→ 标记 PENDING_REVIEW 待人工复核")
    void parseJsonToTxn_shouldMarkPendingReview_whenNoBillFieldsRecognized() {
        // 真实 OCR 对非账单图常见返回：只有一段提示文案，抽不出金额/商户/时间
        String ocrRaw = "{\"data\":{\"content\":{\"支付状态\":\"图片模糊，请重新上传\","
                + "\"商户名\":\"扫码\",\"支付时间\":\"\"}},\"requestId\":\"req-nonbill-001\"}";
        when(ocrLlmFallbackService.structure(anyString())).thenReturn(Optional.empty());

        Txn txn = ocrService.parseJsonToTxn(ocrRaw);

        assertThat(txn).isNotNull();
        assertThat(txn.getAmount()).isNull();
        assertThat(txn.getOcrConfidence()).isEqualTo(0.0);
        assertThat(txn.getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(txn.getOcrSuspiciousFields()).contains("金额", "商户名", "支付时间");
        verify(ocrLlmFallbackService).structure(anyString());
    }

    @Test
    @DisplayName("异常5：模糊截图只识别到时间、缺金额与商户 → LLM 兜底补齐后恢复可信，并标记 OCR_LLM 溯源")
    void parseJsonToTxn_shouldRecoverByLlmFallback_whenFieldsMissing() {
        // 模拟截图关键区域被遮挡：只识别出时间，金额与商户名缺失
        String ocrRaw = "{\"data\":{\"content\":{\"支付时间\":\"2026-12-19 10:30:00\",\"支付状态\":\"支付成功\"}}}";
        OcrStructuredField fixed = new OcrStructuredField();
        fixed.setMerchant("星巴克");
        fixed.setAmount("-32.00");
        fixed.setPaymentTime("2026-12-19 10:30:00");
        fixed.setSummary("咖啡");
        fixed.setDirection("EXPENSE");
        when(ocrLlmFallbackService.structure(anyString())).thenReturn(Optional.of(fixed));

        Txn txn = ocrService.parseJsonToTxn(ocrRaw);

        assertThat(txn).isNotNull();
        assertThat(txn.getCounterpartyEnc()).isEqualTo("星巴克");
        assertThat(txn.getAmount()).isEqualByComparingTo("32.00");
        assertThat(txn.getDirection()).isEqualTo("EXPENSE");
        assertThat(txn.getTxnTime()).isNotNull();
        assertThat(txn.getOcrConfidence()).isEqualTo(1.0);
        assertThat(txn.getClassifySource()).isEqualTo("OCR_LLM");
        assertThat(txn.getStatus()).isNullOrEmpty();
        verify(ocrLlmFallbackService).structure(anyString());
    }

    @Test
    @DisplayName("兼容性1：OCR 中文时间无前导零/无空格（2026年12月7日08:16:26）可正确解析")
    void parseTime_shouldParseChineseLooseFormat() {
        assertThat(ocrService.parseTime("2026年12月7日08:16:26"))
                .isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16, 26));
        assertThat(ocrService.parseTime("2026年12月4日18:04:39"))
                .isEqualTo(LocalDateTime.of(2026, 12, 4, 18, 4, 39));
        assertThat(ocrService.parseTime("2026年12月07日 08:16"))
                .isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16));
        assertThat(ocrService.parseTime("2026年12月7日08：16：26"))
                .isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16, 26));
        assertThat(ocrService.parseTime("2026-12-7 8:16:26"))
                .isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16, 26));
        assertThat(ocrService.parseTime("2026/12/7 08:16:26"))
                .isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16, 26));
        assertThat(ocrService.parseTime("")).isNull();
        assertThat(ocrService.parseTime(null)).isNull();
    }

    @Test
    @DisplayName("兼容性2：完整 OCR 结构识别中文无前导零时间后，交易时间落库且不再标记为可疑字段")
    void parseJsonToTxn_shouldKeepLooseChineseTime() {
        String ocrRaw = "{\"data\":{\"content\":{\"商户名\":\"深圳通\",\"金额\":\"1.20\","
                + "\"支付时间\":\"2026年12月7日08:16:26\",\"商品说明\":\"乘车码乘公交消费\"}}}";

        Txn txn = ocrService.parseJsonToTxn(ocrRaw);

        assertThat(txn).isNotNull();
        assertThat(txn.getTxnTime()).isEqualTo(LocalDateTime.of(2026, 12, 7, 8, 16, 26));
        assertThat(txn.getOcrSuspiciousFields()).doesNotContain("支付时间");
        assertThat(txn.getStatus()).isNotEqualTo("PENDING_REVIEW");
        verify(ocrLlmFallbackService, never()).structure(anyString());
    }
}
