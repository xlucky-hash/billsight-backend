package com.ldj.common.utlis.impl;

import com.ldj.common.utlis.BillParser;
import com.ldj.common.utlis.BillTransferDetector;
import com.ldj.common.utlis.CardLast4Utils;
import com.ldj.pojo.Txn;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Excel 账单解析器：兼容「系统标准表格」与「微信官方导出的 xlsx 账单」。
 *
 * <p>微信官方导出的 xlsx 在前面有 16 行左右的说明（昵称、时间范围、笔数统计），
 * 表头在第 17 行左右；「收/支」列中「/」表示中性交易（提现、理财通等），需要跳过。
 * 本解析器扫描前 40 行定位表头，之后按表头列下标解析数据行。</p>
 */
@Slf4j
@Component
public class ExcelBillParseImpl implements BillParser {

    private static final int HEADER_SCAN_LIMIT = 40;

    @Override
    public boolean support(String fileName) {
        if (fileName == null) return false;
        String lowerCase = fileName.toLowerCase();
        return lowerCase.endsWith(".xlsx") || lowerCase.endsWith(".xls");
    }

    @Override
    public List<Txn> parse(InputStream inputStream) {
        List<Txn> list = new ArrayList<>();
        try (Workbook workBook = WorkbookFactory.create(inputStream)) {
            Sheet sheetAt = workBook.getSheetAt(0);
            if (sheetAt == null) return list;

            DataFormatter formatter = new DataFormatter();
            // {time, merchant, amount, direction, type, category, item, payMethod}，缺失列为 -1
            int[] col = null;
            int headerRowNum = -1;
            int transferSkipped = 0;

            for (Row row : sheetAt) {
                if (row == null) continue;

                // ---------- 1. 定位表头行（跳过顶部说明行） ----------
                if (col == null) {
                    if (row.getRowNum() >= HEADER_SCAN_LIMIT) {
                        break;
                    }
                    col = detectHeader(row, formatter);
                    if (col != null) {
                        headerRowNum = row.getRowNum();
                    }
                    continue;
                }
                if (row.getRowNum() <= headerRowNum) continue;

                // ---------- 2. 解析数据行 ----------
                try {
                    String rawAmount = cellText(row.getCell(col[2]), formatter);
                    String money = rawAmount.replace(",", "").replace("，", "")
                            .replace("¥", "").replace("￥", "").replace(" ", "").trim();
                    if (money.isEmpty()) continue;

                    String direction = normalizeDirection(cellText(row.getCell(col[3]), formatter));
                    if (direction == null) continue;   // 中性交易（「/」/ 不计收支）

                    String typeText = cellAt(row, col[4], formatter);
                    String categoryText = cellAt(row, col[5], formatter);
                    String itemText = cellAt(row, col[6], formatter);
                    // 内部划转（信用卡还款等）不计收支，避免和信用卡账单中的消费重复统计
                    if (BillTransferDetector.isInternalTransfer(typeText, categoryText, itemText)) {
                        transferSkipped++;
                        continue;
                    }

                    Txn txn = new Txn();
                    txn.setCounterpartyEnc(cellText(row.getCell(col[1]), formatter).trim());
                    // 商品说明/摘要：优先展示与分类，缺失时为空串
                    txn.setSummary(itemText);
                    txn.setAmount(new BigDecimal(money));
                    txn.setDirection(direction);
                    txn.setTxnTypeRaw(typeText.isEmpty() ? categoryText : typeText);
                    txn.setCardLast4(CardLast4Utils.extractLast4(cellAt(row, col[7], formatter)));

                    Cell timeCell = row.getCell(col[0]);
                    if (timeCell != null) {
                        if (timeCell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(timeCell)) {
                            txn.setTxnTime(timeCell.getLocalDateTimeCellValue());
                        } else {
                            txn.setTxnTime(parseTime(formatter.formatCellValue(timeCell)));
                        }
                    }

                    List<String> tempRawRecord = new ArrayList<>();
                    for (Cell cell : row) {
                        if (cell == null) continue;
                        tempRawRecord.add(formatter.formatCellValue(cell));
                    }
                    txn.setRecordType("EXCEL_ROW");
                    txn.setTempRawRecord(tempRawRecord.toString().replace("[", "").replace("]", ""));
                    list.add(txn);
                } catch (Exception e) {
                    log.warn("[Excel] 跳过无法解析的账单行：{}", e.getMessage());
                }
            }
            if (col == null) {
                throw new RuntimeException("查找不到表格数据：前 " + HEADER_SCAN_LIMIT
                        + " 行内未找到包含「交易时间/交易对方/金额/收支方向」的表头行");
            }
            if (transferSkipped > 0) {
                log.info("[Excel] 跳过内部划转（信用卡还款等）{} 条", transferSkipped);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("文件解析失败：" + e.getMessage(), e);
        }
        return list;
    }

    /** 取指定列单元格（下标 -1 或越界返回空串） */
    private String cellAt(Row row, int index, DataFormatter formatter) {
        if (index < 0) return "";
        return cellText(row.getCell(index), formatter).trim();
    }

    /**
     * 判断一行是否为表头并返回各列下标；不是表头返回 null。
     * 要求同时具备 时间 / 交易对方 / 金额 / 收支方向 四列；
     * 可选列 {交易类型, 交易分类, 商品说明, 支付方式} 缺失时记为 -1。
     */
    private int[] detectHeader(Row row, DataFormatter formatter) {
        int time = -1, merchant = -1, amount = -1, direction = -1;
        int type = -1, category = -1, item = -1, payMethod = -1;
        for (Cell cell : row) {
            String h = formatter.formatCellValue(cell).trim();
            if (h.isEmpty()) continue;
            if (time == -1 && (h.contains("交易时间") || h.contains("付款时间")
                    || h.equals("时间") || h.contains("日期"))) {
                time = cell.getColumnIndex();
            }
            if (merchant == -1 && (h.contains("交易对方") || h.contains("商户") || h.contains("收款方")
                    || h.equals("对方"))
                    && !h.contains("账号") && !h.contains("账户") && !h.contains("单号")) {
                merchant = cell.getColumnIndex();
            }
            if (amount == -1 && (h.contains("金额") || h.contains("发生额")) && !h.contains("余额")) {
                amount = cell.getColumnIndex();
            }
            if (direction == -1 && (h.contains("收/支") || h.contains("收支") || h.contains("方向"))) {
                direction = cell.getColumnIndex();
            }
            if (type == -1 && h.contains("交易类型")) {
                type = cell.getColumnIndex();
            }
            if (category == -1 && h.contains("交易分类")) {
                category = cell.getColumnIndex();
            }
            if (item == -1 && (h.contains("商品说明") || h.equals("商品") || h.contains("摘要"))) {
                item = cell.getColumnIndex();
            }
            if (payMethod == -1 && (h.contains("支付方式") || h.contains("收/付款方式")
                    || h.contains("收付款方式") || h.contains("付款方式"))) {
                payMethod = cell.getColumnIndex();
            }
        }
        if (time == -1 || merchant == -1 || amount == -1 || direction == -1) {
            return null;
        }
        return new int[]{time, merchant, amount, direction, type, category, item, payMethod};
    }

    private String cellText(Cell cell, DataFormatter formatter) {
        if (cell == null) return "";
        return formatter.formatCellValue(cell).trim();
    }

    /**
     * 收支方向规范化：返回 INCOME / EXPENSE；返回 null 表示跳过该行。
     * 「不计收支」「中性交易」以及微信空白占位符「/」都属中性交易，跳过。
     */
    private String normalizeDirection(String raw) {
        if (raw == null) return "EXPENSE";
        String v = raw.trim().toUpperCase();
        if (v.isEmpty()) return "EXPENSE";
        if (v.equals("/") || v.equals("／") || v.contains("不计") || v.contains("中性")) {
            return null;
        }
        if (v.contains("收入") || v.contains("入账") || v.contains("收款")
                || v.equals("收") || v.equals("INCOME") || v.equals("IN")
                || v.equals("CREDIT") || v.contains("进账")) {
            return "INCOME";
        }
        if (v.contains("支出") || v.contains("消费") || v.contains("付款")
                || v.contains("扣款") || v.equals("支") || v.equals("EXPENSE")
                || v.equals("OUT") || v.equals("DEBIT") || v.contains("出账")) {
            return "EXPENSE";
        }
        return "EXPENSE";
    }

    private LocalDateTime parseTime(String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        if (v.isEmpty()) return null;
        String[] patterns = {
                "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm",
                "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm",
                "yyyy/M/d HH:mm:ss", "yyyy/M/d HH:mm",
                "yyyy.MM.dd HH:mm:ss", "yyyy.MM.dd HH:mm",
        };
        for (String p : patterns) {
            try {
                return LocalDateTime.parse(v, DateTimeFormatter.ofPattern(p));
            } catch (Exception ignore) {
                // 尝试下一个
            }
        }
        return null;
    }
}
