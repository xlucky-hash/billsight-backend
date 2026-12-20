package com.ldj.config;

import com.ldj.utlis.AesGcmEncryptor;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 敏感字符串字段透明加解密 TypeHandler。
 *
 * <p>在 {@code TxnMapper.xml} 的 resultMap 中为 {@code counterparty_enc}
 * 指定该 Handler 后：</p>
 * <ul>
 *   <li>写入：MyBatis 自动把 Java 侧明文加密后落库；</li>
 *   <li>读取：自动把库中密文解密为明文，上层业务（分类引擎、报表、前端）无感。</li>
 * </ul>
 *
 * <p>配置注入方式：MyBatis 通过无参构造反射创建 TypeHandler，不在 Spring 容器内，
 * 因此这里采用「静态持有」模式——由 {@link EncryptorConfig} 在启动时调用
 * {@link #setEncryptProperties(EncryptProperties)} 注入密钥。若配置未注入成功，
 * 将直接抛出异常，避免出现「以为加密了其实存了明文」的静默事故。</p>
 */
public class EncryptedStringTypeHandler extends BaseTypeHandler<String> {

    /** 静态持有加密配置（由 EncryptorConfig 启动时注入） */
    private static EncryptProperties encryptProperties;

    /** 静态密钥字段，读取时直接解引用，避免每次反射读静态字段 */
    private static String aesKey;
    private static String blindKey;
    private static boolean enabled;

    /**
     * 启动时注入加密配置（由 {@link EncryptorConfig} 调用）。
     */
    public static void setEncryptProperties(EncryptProperties properties) {
        encryptProperties = properties;
        if (properties != null) {
            aesKey = properties.getKey();
            blindKey = properties.getBlindKey();
            enabled = properties.isEnabled();
        }
    }

    /** 加密开关关闭时直接透传明文（用于存量明文数据平滑过渡期） */
    private static boolean isEnabled() {
        if (enabled && (aesKey == null || aesKey.isEmpty())) {
            throw new IllegalStateException(
                    "加密已启用但密钥为空，请检查环境变量 FINANCE_ENC_KEY 是否注入");
        }
        return enabled;
    }

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        if (parameter == null) {
            ps.setNull(i, jdbcType == null ? JdbcType.VARCHAR.TYPE_CODE : jdbcType.TYPE_CODE);
            return;
        }
        // 加密开关关闭时透传明文
        ps.setString(i, isEnabled() ? AesGcmEncryptor.encrypt(parameter, aesKey) : parameter);
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        String value = rs.getString(columnName);
        return isEnabled() ? AesGcmEncryptor.decrypt(value, aesKey) : value;
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        String value = rs.getString(columnIndex);
        return isEnabled() ? AesGcmEncryptor.decrypt(value, aesKey) : value;
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        String value = cs.getString(columnIndex);
        return isEnabled() ? AesGcmEncryptor.decrypt(value, aesKey) : value;
    }
}
