package com.claw.core.exception;

/**
 * Claw 业务异常基类，包含错误码便于程序化处理
 */
public class ClawException extends RuntimeException {

    private final String errorCode;

    public ClawException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ClawException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
