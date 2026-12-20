package com.ldj.handler;

import com.ldj.common.exception.BusinessException;
import com.ldj.pojo.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理器：统一捕获 Controller 抛出的异常，
 * 转为规范的 {@link Result}（code=0）响应，避免裸堆栈泄露给前端。
 *
 * <p>捕获顺序由具体到宽泛，Spring 会自动匹配最具体的处理器。</p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 业务异常：返回业务提示信息（如"账单不存在""OCR识别失败"）。
     */
    @ExceptionHandler(BusinessException.class)
    public Result handleBusinessException(BusinessException e) {
        log.warn("业务异常：{}", e.getMessage());
        return Result.error(e.getMessage());
    }

    /**
     * 参数校验异常：提取第一条字段校验错误信息返回。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result handleValidException(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String msg = fieldError != null ? fieldError.getDefaultMessage() : "参数校验失败";
        log.warn("参数校验失败：{}", msg);
        return Result.error(msg);
    }

    /**
     * 越权/未授权访问：返回 403 状态码。
     */
    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result handleSecurityException(SecurityException e) {
        log.warn("越权访问：{}", e.getMessage());
        return Result.error("无权限访问该资源");
    }

    /**
     * 兜底异常：记录完整日志留痕，对外只返回友好提示，不泄露内部细节。
     */
    @ExceptionHandler(Exception.class)
    public Result handleException(Exception e) {
        log.error("系统异常：", e);
        return Result.error("系统繁忙，请稍后重试");
    }
}
