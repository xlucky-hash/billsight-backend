package com.ldj.mapper;

import com.ldj.pojo.EngineOverview;
import com.ldj.pojo.EvalSample;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 智能引擎看板：只读统计查询（不修改任何业务数据）
 */
@Mapper
public interface EngineMapper {

    /** 用户规则总数 */
    @Select("select count(*) from user_rule where user_id = #{userId} and enabled = 1")
    Integer countRules(Integer userId);

    /** 规则累计命中总次数 */
    @Select("select coalesce(sum(hit_count), 0) from user_rule where user_id = #{userId} and enabled = 1")
    Integer sumHitCount(Integer userId);

    /** 规则命中趋势：按天统计规则创建/命中（用 updated_at 作为趋势时间轴，累计 hit_count） */
    @Select("select date(updated_at) as date, sum(hit_count) as hitCount " +
            "from user_rule where user_id = #{userId} and enabled = 1 " +
            "group by date(updated_at) order by date(updated_at)")
    List<EngineOverview.RuleHitTrend> ruleHitTrend(Integer userId);

    /** 贝叶斯已学习的分类数 */
    @Select("select count(*) from bayes_category_stat")
    Integer countBayesCategory();

    /** 贝叶斯词频库词条总数 */
    @Select("select count(*) from bayes_word_freq")
    Integer countBayesWord();

    /** 贝叶斯词频 Top N */
    @Select("select category_name as categoryName, word, freq_count as freqCount " +
            "from bayes_word_freq order by freq_count desc, id asc limit #{limit}")
    List<EngineOverview.WordFreqItem> wordFreqTop(@Param("limit") int limit);

    /** 修正率分子：被用户改过分类的账单数 */
    @Select("select count(*) from txn where user_id = #{userId} and corrected = 1")
    Integer countCorrected(Integer userId);

    /** 修正率分母：全部账单数（排除已忽略） */
    @Select("select count(*) from txn where user_id = #{userId} and status != 'IGNORED'")
    Integer countTotalTxn(Integer userId);

    /** 评测集：当前用户所有被人工修正过的账单（含真实分类ID与分类名） */
    @Select("select t.id, t.counterparty_enc as counterpartyEnc, t.summary, " +
            "t.category_id as categoryId, c.name as categoryName " +
            "from txn t left join category c on t.category_id = c.id " +
            "where t.user_id = #{userId} and t.corrected = 1 and t.status != 'IGNORED'")
    List<EvalSample> selectEvalSamples(Integer userId);
}
