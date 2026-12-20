package com.ldj.service.impl;

import com.ldj.common.exception.BusinessException;
import com.ldj.common.utlis.BillParser;
import com.ldj.common.utlis.FileStorage;
import com.ldj.pojo.FetchContext;
import com.ldj.pojo.Txn;
import com.ldj.service.OcrService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 文件/OCR 数据源单元测试。
 * 重点验证非账单图片（OCR 识别不到金额/识别不到票证）时抛出用户可读的中文业务异常，
 * 而不是把数据库 "amount cannot be null" 之类的技术报错透出给用户。
 */
@ExtendWith(MockitoExtension.class)
class FileBillSourceTest {

    @Mock
    private BillParser billParser;

    @Mock
    private FileStorage fileStorage;

    @Mock
    private OcrService ocrService;

    private FileBillSource fileBillSource;

    @BeforeEach
    void setUp() {
        fileBillSource = new FileBillSource(List.of(billParser), fileStorage, ocrService);
        lenient().when(fileStorage.load(anyInt(), anyString()))
                .thenAnswer(invocation -> new ByteArrayInputStream(new byte[]{1, 2, 3}));
    }

    private FetchContext imageContext() {
        return new FetchContext(1, null, "1/202612/abc.jpg", ".jpg", null, null);
    }

    @Test
    void ocrImageWithAmountShouldReturnOneTxn() {
        Txn txn = new Txn();
        txn.setAmount(new BigDecimal("12.50"));
        when(ocrService.recognizeImage(any())).thenReturn(txn);

        List<Txn> result = fileBillSource.fetch(imageContext());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getAmount()).isEqualByComparingTo("12.50");
    }

    @Test
    void ocrImageWithoutRecognizableBillShouldThrowFriendlyMessage() {
        when(ocrService.recognizeImage(any())).thenReturn(null);

        assertThatThrownBy(() -> fileBillSource.fetch(imageContext()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未识别到有效账单信息");
    }

    @Test
    void ocrImageWithoutAmountShouldThrowFriendlyMessage() {
        Txn txn = new Txn();
        txn.setAmount(null);
        txn.setCounterpartyEnc("某商户");
        when(ocrService.recognizeImage(any())).thenReturn(txn);

        assertThatThrownBy(() -> fileBillSource.fetch(imageContext()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未识别到交易金额");
    }

    @Test
    void csvFileShouldRouteToBillParser() {
        when(billParser.support(anyString())).thenReturn(true);
        Txn txn = new Txn();
        txn.setAmount(new BigDecimal("8.00"));
        when(billParser.parse(any())).thenReturn(List.of(txn));

        FetchContext ctx = new FetchContext(1, null, "1/202612/bill.csv", ".csv", null, null);
        List<Txn> result = fileBillSource.fetch(ctx);

        assertThat(result).hasSize(1);
    }
}
