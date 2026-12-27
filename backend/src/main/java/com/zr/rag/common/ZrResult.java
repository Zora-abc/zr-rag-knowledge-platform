package com.zr.rag.common;

import lombok.Data;

import java.io.Serializable;

@Data
public class ZrResult<T> implements Serializable {
    private int code;
    private String message;
    private T data;

    public static <T> ZrResult<T> ok(T data) {
        ZrResult<T> r = new ZrResult<>();
        r.setCode(200);
        r.setMessage("OK");
        r.setData(data);
        return r;
    }

    public static <T> ZrResult<T> ok() {
        return ok(null);
    }

    public static <T> ZrResult<T> fail(int code, String message) {
        ZrResult<T> r = new ZrResult<>();
        r.setCode(code);
        r.setMessage(message);
        return r;
    }
}
