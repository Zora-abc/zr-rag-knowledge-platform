package com.zr.rag.common;

public enum ErrorCode {
    BAD_REQUEST(400, "请求参数不合法"),
    UNSUPPORTED_FILE(4001, "仅支持 PDF / DOCX / MD / TXT 文件"),
    FILE_TOO_LARGE(4002, "文件大小不能超过 10MB"),
    PARSE_FAILED(4003, "文档解析失败"),
    EMBED_FAILED(4004, "向量生成失败"),
    LLM_FAILED(4005, "大模型生成失败"),
    NOT_FOUND(404, "资源不存在"),
    INTERNAL_ERROR(500, "服务内部错误");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
