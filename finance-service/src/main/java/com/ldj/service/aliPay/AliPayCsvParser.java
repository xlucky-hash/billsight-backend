package com.ldj.service.aliPay;

import com.ldj.pojo.Txn;
import com.opencsv.CSVReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/*
* 支付包表格专用解析
* */
@Slf4j
@Component
public class AliPayCsvParser {

    public List<Txn> parse(InputStream inputStream)
    {
        List<Txn> txns = new ArrayList<>();
        try(CSVReader reader = new CSVReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String[] header = reader.readNext();
            if(header == null)
            {
                return txns;
            }
            // 定位：交易时间/交易对方/收支/金额/商品说明
            int timeIdx= -1, merchantIdx = -1, dirIdx = -1, amountIdx = -1, itemIdx = -1;
            for (int i = 0; i < header.length; i++) {
                String h = header[i] == null ? "" : header[i].trim();
                if (h.contains("交易时间") || h.contains("时间"))
                {
                    timeIdx = i;
                } else if (h.contains("交易对方") || h.contains("对方"))
                {
                    merchantIdx = i;
                } else if (h.contains("收/支") || h.contains("收支"))
                {
                    dirIdx = i;
                } else if (h.contains("金额")) {
                    amountIdx = i;
                } else if (itemIdx == -1 && (h.contains("商品说明") || h.contains("商品") || h.contains("摘要"))) {
                    itemIdx = i;
                }
            }

            if(merchantIdx == -1 || amountIdx == -1 || dirIdx == -1){
                 log.warn("支付宝账单CSV表头不符合预期，无法解析：{}", String.join(",", header));
                 return txns;
            }

            String[] row;
            int line = -1;
            while((row = reader.readNext()) != null)
            {
                line ++;
                if (row.length <= Math.max(merchantIdx, amountIdx))
                {
                    continue;
                }
                try
                {
                    String amountStr = row[amountIdx].trim().replace(",", "");
                    if (amountStr.isEmpty())
                    {
                        continue;
                    }
                    Txn txn = new Txn();
                    txn.setRecordType("API_JSON");
                    txn.setCounterpartyEnc(row[merchantIdx].trim());
                    if (itemIdx != -1 && itemIdx < row.length) {
                        txn.setSummary(row[itemIdx].trim());
                    }
                    txn.setDirection(normalizeDirection(row[dirIdx]));
                    txn.setAmount(new BigDecimal(amountStr));
                    if (timeIdx != -1 && timeIdx < row.length && !row[timeIdx].isEmpty()) {
                        txn.setTxnTime(parseTime(row[timeIdx].trim()));
                    }
                    txns.add(txn);
                }catch (Exception e){
                    log.error("[支付宝] 账单 CSV 解析异常：{}", e.getMessage(), e);
                }
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return txns;
    }

    private String normalizeDirection(String raw) {
        if(raw == null)
        {
            return "EXPENSE";
        }
        String v = raw.trim();
        if(v.contains("收入") || v.contains("入账"))
        {
            return "INCOME";
        }
        return "EXPENSE";
    }

    /**
     * 宽容解析交易时间，支持「到秒」「到分钟」「到日」等多种常见格式。
     *
     * <p>支付宝账单时间可能只精确到分钟（如 "2026-12-15 12:51"），
     * 也可能到秒（"2026-12-15 12:51:30"）。逐个尝试，解析失败返回 null，
     * 由上层跳过该行而不抛异常中断整批。</p>
     */
    private LocalDateTime parseTime(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        // 按「格式字符串 + 是否可选秒」依次尝试，兼容点号/斜杠分隔的日期
        String[][] candidates = {
                {"yyyy-MM-dd HH:mm:ss", " "},
                {"yyyy-MM-dd HH:mm", " "},
                {"yyyy.MM.dd HH:mm:ss", " "},
                {"yyyy.MM.dd HH:mm", " "},
                {"yyyy/MM/dd HH:mm:ss", " "},
                {"yyyy/MM/dd HH:mm", " "},
        };
        for (String[] c : candidates) {
            try {
                return LocalDateTime.parse(v, DateTimeFormatter.ofPattern(c[0]));
            } catch (Exception ignore) {
                // 尝试下一个格式
            }
        }
        return null;
    }
}
