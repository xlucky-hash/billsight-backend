package com.ldj.service.impl;

import com.ldj.common.exception.BusinessException;
import com.ldj.common.utlis.BillParser;
import com.ldj.common.utlis.FileStorage;
import com.ldj.pojo.FetchContext;
import com.ldj.pojo.Txn;
import com.ldj.service.BillSource;
import com.ldj.service.OcrService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 文件/OCR 数据源：把现有的 CSV / Excel / 图片 OCR 导入逻辑收编为 {@link BillSource} 实现。
 *
 * <p>由原来的 {@code BillImportServiceImpl.processImport / processOcrImport} 中的解析逻辑迁移而来，
 * 按后缀路由：图片走 OCR，表格走 BillParser。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileBillSource implements BillSource {

    private final List<BillParser> billParser;
    private final FileStorage fileStorage;
    private final OcrService ocrService;

    @Override
    public String sourceType() {
        return "FILE";
    }

    @Override
    public List<Txn> fetch(FetchContext context) {
        String ext = context.getExt() == null ? "" : context.getExt().toLowerCase();

        // 图片 → OCR 识别（单笔）
        if (ext.equals(".png") || ext.equals(".jpg") || ext.equals(".jpeg")
                || ext.equals(".webp") || ext.equals(".gif") || ext.equals(".bmp")) {
            try (InputStream inputStream = fileStorage.load(context.getUserId(), context.getObjectKey())) {
                Txn txn = ocrService.recognizeImage(inputStream);
                return txn == null ? List.of() : List.of(txn);
            } catch (IOException e) {
                log.error("OCR 文件读取失败", e);
                throw new BusinessException("文件读取失败", e);
            }
        }

        // 表格 → BillParser 解析（CSV/Excel）
        BillParser parser = billParser.stream()
                .filter(p -> p.support(context.getObjectKey()))
                .findFirst()
                .orElseThrow(() -> new BusinessException("未找到合适的解析器"));

        try (InputStream inputStream = fileStorage.load(context.getUserId(), context.getObjectKey())) {
            return parser.parse(inputStream);
        } catch (IOException e) {
            log.error("账单文件解析失败", e);
            throw new BusinessException("文件解析失败", e);
        }
    }
}
