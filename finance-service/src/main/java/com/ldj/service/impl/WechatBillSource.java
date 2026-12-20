package com.ldj.service.impl;

import com.ldj.pojo.FetchContext;
import com.ldj.pojo.Txn;
import com.ldj.service.BillSource;
import com.ldj.service.aliPay.MockBillSourceSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 微信支付账单数据源（Mock）。
 *
 * 微信支付商户号需企业资质，个人无法申请，故采用 Mock 模拟微信账单查询接口。
 * 结构上与 {@link AlipayBillSource} 对齐，仅 sourceType 与模拟商户不同。
 * 将来若有商户号，在此接入微信支付账单下载接口即可。
 */
@Slf4j
@Component
public class WechatBillSource implements BillSource {

    @Override
    public String sourceType() {
        return "WECHAT";
    }

    @Override
    public List<Txn> fetch(FetchContext context) {
        log.info("[微信] 使用 Mock 模拟账单数据（个人无商户号）");
        return MockBillSourceSupport.mockWechat();
    }
}
