package com.ldj.financecommon;

import com.ldj.common.utlis.impl.ExcelBillParseImpl;
import com.ldj.pojo.Txn;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * ExcelBillParseImpl 单元测试：微信官方导出 xlsx 形态（说明行 + 表头 + 交易类型/商品/支付方式列）。
 */
class ExcelBillParseImplTest {

    private final ExcelBillParseImpl parser = new ExcelBillParseImpl();

    private List<Txn> parse(byte[] xlsx) {
        return parser.parse(new ByteArrayInputStream(xlsx));
    }

    private byte[] buildWechatLikeWorkbook() throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("微信支付账单明细");
            // 顶部说明行
            Row r0 = sheet.createRow(0);
            r0.createCell(0).setCellValue("微信支付账单明细");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("微信昵称：[测试用户]");
            // 表头行
            String[] header = {"交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)", "支付方式", "当前状态"};
            Row rh = sheet.createRow(2);
            for (int i = 0; i < header.length; i++) {
                rh.createCell(i).setCellValue(header[i]);
            }
            // 数据行 1：信用卡还款 → 应被跳过
            String[][] rows = {
                    {"2026-12-14 09:00:00", "信用卡还款", "招商银行", "还款", "支出", "¥500.00", "招商银行信用卡(1234)", "支付成功"},
                    {"2026-12-15 12:51:30", "商户消费", "麦当劳", "套餐", "支出", "¥36.50", "零钱", "支付成功"},
                    {"2026-12-16 10:00:00", "商户消费", "全家", "便当", "支出", "¥15.00", "招商银行信用卡(1234)", "支付成功"},
            };
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(3 + r);
                for (int c = 0; c < rows[r].length; c++) {
                    row.createCell(c).setCellValue(rows[r][c]);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void skipsCreditCardRepaymentAndExtractsCardLast4() throws Exception {
        List<Txn> list = parse(buildWechatLikeWorkbook());
        assertEquals(2, list.size());

        Txn first = list.get(0);
        assertEquals("麦当劳", first.getCounterpartyEnc());
        assertEquals(new BigDecimal("36.50"), first.getAmount());
        assertEquals("EXPENSE", first.getDirection());
        assertNull(first.getCardLast4());
        assertEquals("商户消费", first.getTxnTypeRaw());
        assertEquals("套餐", first.getSummary());

        Txn second = list.get(1);
        assertEquals("全家", second.getCounterpartyEnc());
        assertEquals("1234", second.getCardLast4());
        assertEquals("商户消费", second.getTxnTypeRaw());
        assertEquals("便当", second.getSummary());
    }
}
