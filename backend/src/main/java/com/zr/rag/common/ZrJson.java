package com.zr.rag.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class ZrJson {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ZrJson() {
    }

    public static String toJson(Object obj) {
        try {
            return MAPPER.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new ZrBizException(ErrorCode.INTERNAL_ERROR, "JSON 序列化失败: " + e.getMessage());
        }
    }

    public static <T> T fromJson(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new ZrBizException(ErrorCode.INTERNAL_ERROR, "JSON 反序列化失败: " + e.getMessage());
        }
    }
}
