package com.example.backend.knowledge.setup.domain;

/** 设置操作的稳定业务错误，客户端可据此刷新或修正字段。 */
public final class McpSetupException extends RuntimeException {
    private final String code;

    public McpSetupException(String code, String message) {
        super(code + ": " + message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
