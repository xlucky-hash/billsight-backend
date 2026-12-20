package com.ldj.financecommon;

import com.ldj.common.utlis.impl.CsvBillParseImpl;
import com.ldj.pojo.Txn;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * CsvBillParseImpl 单元测试：覆盖标准 4 列 CSV 与支付宝/微信官方导出 CSV 两种真实格式。
 */
class CsvBillParseImplTest {

    private final CsvBillParseImpl parser = new CsvBillParseImpl();

    private List<Txn> parse(String csv) {
        return parser.parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    /** 系统标准 4 列 CSV（管理后台/模板格式）。 */
    @Test
    void parsesStandardCsv() {
        String csv = "\uFEFF交易时间,交易对方,金额(元),收支方向\n"
                + "2026-12-15 12:51:30,麦当劳,36.50,支出\n"
                + "2026-12-15 09:00:00,工资入账,8000.00,收入\n";
        List<Txn> list = parse(csv);
        assertEquals(2, list.size());
        assertEquals("麦当劳", list.get(0).getCounterpartyEnc());
        assertEquals(new BigDecimal("36.50"), list.get(0).getAmount());
        assertEquals("EXPENSE", list.get(0).getDirection());
        assertEquals("2026-12-15T12:51:30", list.get(0).getTxnTime().toString());
        assertEquals("INCOME", list.get(1).getDirection());
        assertEquals("", list.get(0).getSummary());
    }

    /** 微信官方导出 CSV：顶部 16 行说明 + 「收/支」列 + ¥ 金额 + 「不计收支」+ 「对方账号」干扰列。 */
    @Test
    void parsesWechatOfficialCsv() {
        String csv = "\uFEFF微信支付账单明细,,,,,,,,\n"
                + "微信昵称：[测试用户],,,,,,,,\n"
                + "起始时间：[2026-10-01 00:00:00] 终止时间：[2026-12-18 23:59:59],,,,,,,,\n"
                + "----------------------微信支付账单明细列表--------------------,,,,,,,,\n"
                + "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注\n"
                + "2026-12-15 12:51:30,商户消费,麦当劳,套餐,\"支出\",\"¥36.50\",零钱,支付成功,4200001,1001,\"/\"\n"
                + "2026-12-14 09:00:00,微信红包,张三,红包,\"收入\",\"¥88.00\",零钱,已存入零钱,4200002,1002,\"/\"\n"
                + "2026-12-13 08:00:00,零钱提现,工商银行,/, \"不计收支\",\"¥500.00\",零钱,已到账,4200003,1003,\"/\"\n";
        List<Txn> list = parse(csv);
        // 说明行不算账单；「不计收支」的提现被跳过
        assertEquals(2, list.size());
        assertEquals("麦当劳", list.get(0).getCounterpartyEnc());
        assertEquals(new BigDecimal("36.50"), list.get(0).getAmount());
        assertEquals("EXPENSE", list.get(0).getDirection());
        assertEquals("INCOME", list.get(1).getDirection());
        assertEquals(new BigDecimal("88.00"), list.get(1).getAmount());
        assertEquals("套餐", list.get(0).getSummary());
        assertEquals("红包", list.get(1).getSummary());
    }

    /** 支付宝官方导出 CSV：存在「交易对方」与「对方账号」两列，不能取错列；时间可只到分钟。 */
    @Test
    void parsesAlipayOfficialCsv() {
        String csv = "\uFEFF支付宝交易流水证明,,,,,,,,,,\n"
                + "导出人：张三,,,,,,,,,,\n"
                + "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注\n"
                + "2026-12-14 17:30,餐饮美食,甜啦啦,2088***1234,冰淇淋,支出,1.96,余额宝,交易成功,20261214001,7001,\n"
                + "2026-12-15 12:51,转账红包,李四,2088***5678,转账,不计收支,100.00,余额,交易成功,20261215001,7002,\n"
                + "2026-12-15 09:10,投资理财,余额宝,/,收益发放,收入,0.88,余额宝,交易成功,20261215002,7003,\n";
        List<Txn> list = parse(csv);
        assertEquals(2, list.size());
        assertEquals("甜啦啦", list.get(0).getCounterpartyEnc());
        assertEquals(new BigDecimal("1.96"), list.get(0).getAmount());
        assertEquals("2026-12-14T17:30", list.get(0).getTxnTime().toString());
        assertEquals("EXPENSE", list.get(0).getDirection());
        assertEquals("余额宝", list.get(1).getCounterpartyEnc());
        assertEquals("INCOME", list.get(1).getDirection());
        assertEquals("冰淇淋", list.get(0).getSummary());
        assertEquals("收益发放", list.get(1).getSummary());
        assertNotNull(list.get(1).getTxnTime());
    }

    /** 支付宝/微信 CSV：信用卡还款被识别为内部划转跳过；支付方式中的卡尾号被提取。 */
    @Test
    void skipsCreditCardRepaymentAndExtractsCardLast4() {
        String csv = "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注\n"
                + "2026-12-14 17:30,信用借还,招商银行,/,信用卡还款,支出,500.00,招商银行信用卡(1234),交易成功,1,1,\n"
                + "2026-12-14 18:00,餐饮美食,全家,2088***1234,便当,支出,15.00,招商银行信用卡(1234),交易成功,2,2,\n";
        List<Txn> list = parse(csv);
        assertEquals(1, list.size());
        assertEquals("全家", list.get(0).getCounterpartyEnc());
        assertEquals("1234", list.get(0).getCardLast4());
        assertEquals("餐饮美食", list.get(0).getTxnTypeRaw());
    }

    /** 非账单文件（没有表头）应抛错，而不是静默返回空。 */
    @Test
    void rejectsFileWithoutHeader() {
        String csv = "姓名,年龄\n张三,18\n";
        try {
            parse(csv);
            throw new AssertionError("应抛出异常");
        } catch (RuntimeException e) {
            assertEquals(true, e.getMessage().contains("查找不到表格数据"));
        }
    }
}
