package com.ldj.pojo;

import lombok.Data;

/**
 * AI 消费洞察结果
 * <p>由大模型基于月度报表数据生成自然语言消费洞察；大模型不可用时由规则兜底生成。
 * 无论何种来源，前端都能拿到可展示的文案。</p>
 */
@Data
public class LlmInsight {
    /** 洞察文案（大模型生成或规则兜底生成的自然语言文本） */
    private String content;
    /** 是否来自规则兜底（true=LLM 失败降级；false=真实大模型生成） */
    private Boolean fromFallback;
}
