package com.ldj.mapper;

import com.ldj.pojo.ShareLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ShareLinkMapper {

    /** 插入分享链接 */
    void insert(ShareLink shareLink);

    /** 按 token 查询（含已撤销，供访问校验） */
    ShareLink selectByToken(@Param("token") String token);

    /** 查询我的分享列表 */
    List<ShareLink> selectMine(@Param("userId") Integer userId);

    /** 浏览次数 +1 */
    void incrementViewCount(@Param("token") String token);

    /** 撤销分享（软删 status=0） */
    void revoke(@Param("token") String token, @Param("userId") Integer userId);
}
