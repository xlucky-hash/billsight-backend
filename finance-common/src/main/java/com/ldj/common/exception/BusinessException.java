package com.ldj.common.exception;

/**
 * 业务异常：用于主动抛出可预期的业务错误，
 * 由全局异常处理器统一捕获并转为 Result.error(msg)。
 *
 * <p>相比裸 {@link RuntimeException}，业务异常能携带明确的、对用户友好的
 * 提示信息，且不会被兜底异常分支当成"系统错误"吞掉堆栈。</p>
 */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }

    public BusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
