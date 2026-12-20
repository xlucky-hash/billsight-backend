package com.ldj.service;

import java.util.Optional;
import java.util.function.Consumer;

public interface LlmService {

    public Optional<String> classify(String merchant, String summary);

    public String parseContentFromJson(String json);

    /**
     * 生成消费洞察文案（区别于 classify：不做分类词白名单校验，直接返回模型生成的自然语言文本）。
     *
     * @param prompt 已拼接好的完整提示词
     * @return 模型生成的洞察文案；熔断/限流/失败时返回 Optional.empty()，由调用方走规则兜底
     */
    public Optional<String> generateInsight(String prompt);

    /**
     * 流式生成消费洞察：调用大模型 stream 接口，把增量文本逐块回调给 onChunk。
     *
     * @param prompt  已拼接好的完整提示词
     * @param onChunk 每个增量文本片段的回调（可能被多次调用）
     * @return 完整文案（供调用方在流结束后做兜底/缓存判断）；熔断/限流/失败时返回 Optional.empty()
     */
    public Optional<String> streamInsight(String prompt, Consumer<String> onChunk);
}
