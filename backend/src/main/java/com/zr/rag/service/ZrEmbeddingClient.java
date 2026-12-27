package com.zr.rag.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.zr.rag.common.ErrorCode;
import com.zr.rag.common.ZrBizException;
import com.zr.rag.common.ZrHttpClient;
import com.zr.rag.common.ZrJson;
import com.zr.rag.config.ZrProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 可插拔 Embedding 客户端：local（零依赖哈希投影）/ dashscope / ollama。
 * DeepSeek 官方未提供 Embedding 接口，故生成侧与向量侧分开配置。
 */
@Component
public class ZrEmbeddingClient {
    private final ZrProperties properties;

    public ZrEmbeddingClient(ZrProperties properties) {
        this.properties = properties;
    }

    public String providerModel() {
        return properties.getEmbedding().getProvider() + ":" + properties.getEmbedding().getModel();
    }

    public List<double[]> embed(List<String> texts) {
        if (texts == null || texts.isEmpty()) return List.of();
        String provider = properties.getEmbedding().getProvider().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "local" -> texts.stream().map(this::localEmbed).toList();
            case "dashscope" -> httpEmbed(texts, true);
            case "ollama" -> httpEmbed(texts, false);
            default -> throw new ZrBizException(ErrorCode.EMBED_FAILED, "未知 Embedding provider: " + provider);
        };
    }

    private List<double[]> httpEmbed(List<String> texts, boolean openAiStyle) {
        ZrProperties.Embedding cfg = properties.getEmbedding();
        String url = openAiStyle
                ? trimSlash(cfg.getBaseUrl()) + "/embeddings"
                : trimSlash(cfg.getBaseUrl()) + "/api/embed";
        Map<String, String> headers = new HashMap<>();
        if (openAiStyle && cfg.getApiKey() != null && !cfg.getApiKey().isBlank()) {
            headers.put("Authorization", "Bearer " + cfg.getApiKey());
        }
        List<double[]> result = new ArrayList<>();
        // 分批，避免单次请求过大
        for (int start = 0; start < texts.size(); start += 16) {
            List<String> batch = texts.subList(start, Math.min(texts.size(), start + 16));
            Map<String, Object> body = new HashMap<>();
            body.put("model", cfg.getModel());
            body.put("input", batch);
            if (openAiStyle) body.put("dimensions", cfg.getDimension());
            String raw = ZrHttpClient.postJson(url, ZrJson.toJson(body), headers, 45);
            try {
                JsonNode root = ZrJson.fromJson(raw, JsonNode.class);
                JsonNode data = root.path("data");
                if (!data.isArray() || data.size() != batch.size()) {
                    throw new ZrBizException(ErrorCode.EMBED_FAILED, "Embedding 响应格式异常");
                }
                for (JsonNode item : data) {
                    JsonNode arr = item.path("embedding");
                    double[] vec = new double[arr.size()];
                    for (int i = 0; i < arr.size(); i++) vec[i] = arr.get(i).asDouble();
                    result.add(l2Normalize(vec));
                }
            } catch (ZrBizException e) {
                throw e;
            } catch (Exception e) {
                throw new ZrBizException(ErrorCode.EMBED_FAILED, "解析 Embedding 响应失败: " + e.getMessage());
            }
        }
        return result;
    }

    /**
     * 无密钥确定性向量：字符 unigram + bigram + 英文词 多哈希投影，L2 归一化。
     * 用于免密钥跑通全链路与对照评测；生产环境切换 dashscope / ollama。
     */
    public double[] localEmbed(String text) {
        int dim = properties.getEmbedding().getDimension();
        double[] vec = new double[dim];
        String s = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) continue;
            addToken(vec, dim, String.valueOf(c), 1.0);
            if (i + 1 < s.length() && !Character.isWhitespace(s.charAt(i + 1))) {
                addToken(vec, dim, s.substring(i, i + 2), 1.6);
            }
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[a-z0-9_]{3,}").matcher(s);
        while (m.find()) {
            addToken(vec, dim, m.group(), 2.0);
        }
        return l2Normalize(vec);
    }

    private void addToken(double[] vec, int dim, String token, double weight) {
        int h = token.hashCode();
        for (int k = 0; k < 2; k++) {
            int idx = Math.floorMod(h + k * 31 * 7919, dim);
            double sign = ((h >>> (k + 1)) & 1) == 0 ? 1.0 : -1.0;
            vec[idx] += sign * weight;
        }
    }

    private double[] l2Normalize(double[] v) {
        double norm = 0.0;
        for (double x : v) norm += x * x;
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < v.length; i++) v[i] /= norm;
        }
        return v;
    }

    private String trimSlash(String url) {
        return url == null ? "" : url.replaceAll("/+$", "");
    }
}
