package com.zr.rag.common;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

public final class ZrHttpClient {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private ZrHttpClient() {
    }

    public static String postJson(String url, String body, Map<String, String> headers, int timeoutSeconds) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (headers != null) {
                headers.forEach(builder::header);
            }
            HttpResponse<String> resp = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new ZrBizException(ErrorCode.INTERNAL_ERROR,
                        "HTTP " + resp.statusCode() + ": " + abbreviate(resp.body()));
            }
            return resp.body();
        } catch (ZrBizException e) {
            throw e;
        } catch (Exception e) {
            throw new ZrBizException(ErrorCode.INTERNAL_ERROR, "HTTP 请求失败: " + e.getMessage());
        }
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
