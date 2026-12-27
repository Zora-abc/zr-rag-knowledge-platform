package com.zr.rag.service;

import com.zr.rag.common.ZrJson;
import com.zr.rag.config.ZrProperties;
import com.zr.rag.dto.ZrRetrievalResult;
import com.zr.rag.dto.ZrRetrievedChunk;
import com.zr.rag.entity.KbChunk;
import com.zr.rag.entity.KbDocument;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 混合检索：向量余弦召回 + BM25 召回 + RRF 融合 + 规则重排 + 阈值拒答。
 * 支持 VECTOR / HYBRID / HYBRID_RERANK 三种策略，供离线对照评测。
 */
@Component
public class ZrHybridRetriever {
    private final ZrProperties properties;
    private final ZrEmbeddingClient embeddingClient;

    public ZrHybridRetriever(ZrProperties properties, ZrEmbeddingClient embeddingClient) {
        this.properties = properties;
        this.embeddingClient = embeddingClient;
    }

    public ZrRetrievalResult retrieve(String question, String strategy,
                                      List<KbChunk> chunks, Map<Long, KbDocument> docMap) {
        long start = System.currentTimeMillis();
        ZrProperties.Retrieval cfg = properties.getRetrieval();
        String mode = strategy == null ? "HYBRID_RERANK" : strategy.toUpperCase(Locale.ROOT);

        long embStart = System.currentTimeMillis();
        double[] qVec = embeddingClient.embed(List.of(question)).get(0);
        long embMs = System.currentTimeMillis() - embStart;

        List<Scored> vectorRank = new ArrayList<>();
        for (KbChunk chunk : chunks) {
            double[] cVec = parseEmbedding(chunk.getEmbedding());
            vectorRank.add(new Scored(chunk, cosine(qVec, cVec), 0.0));
        }
        vectorRank.sort(Comparator.comparingDouble((Scored s) -> s.vector).reversed());
        List<Scored> vectorTop = vectorRank.subList(0, Math.min(cfg.getVectorTopK(), vectorRank.size()));

        // BM25 打分（语料统计基于当前全量分块）
        List<String> qTokens = tokenize(question);
        Map<String, Double> idf = buildIdf(chunks);
        double avgDl = chunks.stream().mapToInt(c -> tokenize(c.getContent()).size()).average().orElse(1.0);
        List<Scored> bm25Rank = new ArrayList<>();
        for (Scored s : vectorRank) {
            double bm25 = bm25(qTokens, tokenize(s.chunk.getContent()), idf, avgDl);
            s.bm25 = bm25;
            bm25Rank.add(s);
        }
        bm25Rank.sort(Comparator.comparingDouble((Scored s) -> s.bm25).reversed());
        List<Scored> bm25Top = bm25Rank.subList(0, Math.min(cfg.getBm25TopK(), bm25Rank.size()));

        int k = cfg.getRrfK();
        Map<Long, Double> rrf = new LinkedHashMap<>();
        Map<Long, Integer> vectorRankMap = new HashMap<>();
        Map<Long, Integer> bm25RankMap = new HashMap<>();
        for (int i = 0; i < vectorTop.size(); i++) vectorRankMap.put(vectorTop.get(i).chunk.getId(), i + 1);
        for (int i = 0; i < bm25Top.size(); i++) bm25RankMap.put(bm25Top.get(i).chunk.getId(), i + 1);
        Set<Long> allIds = new HashSet<>(vectorRankMap.keySet());
        allIds.addAll(bm25RankMap.keySet());
        double maxRrf = mode.equals("VECTOR") ? 1.0 / (k + 1) : 2.0 / (k + 1);
        for (Long id : allIds) {
            double score = 0.0;
            if (vectorRankMap.containsKey(id)) score += 1.0 / (k + vectorRankMap.get(id));
            if (!mode.equals("VECTOR") && bm25RankMap.containsKey(id)) {
                score += 1.0 / (k + bm25RankMap.get(id));
            }
            rrf.put(id, score / maxRrf);
        }

        Map<Long, Scored> byId = new HashMap<>();
        for (Scored s : vectorRank) byId.put(s.chunk.getId(), s);

        List<Scored> fused = new ArrayList<>();
        for (Map.Entry<Long, Double> e : rrf.entrySet()) {
            Scored s = byId.get(e.getKey());
            s.rrf = e.getValue();
            // 规则重排：标题命中 + 关键词覆盖加权
            if (mode.equals("HYBRID_RERANK")) {
                double titleBoost = titleBoost(qTokens, s.chunk.getSectionTitle());
                double coverage = keywordCoverage(qTokens, s.chunk.getContent());
                s.fusedScore = 0.70 * s.rrf + 0.15 * titleBoost + 0.15 * coverage;
            } else {
                s.fusedScore = s.rrf;
            }
            fused.add(s);
        }
        fused.sort(Comparator.comparingDouble((Scored s) -> s.fusedScore).reversed());

        List<Scored> top = fused.subList(0, Math.min(cfg.getRerankTopK(), fused.size()));
        double topScore = top.isEmpty() ? 0.0 : top.get(0).fusedScore;
        double topVector = vectorRank.isEmpty() ? 0.0 : vectorRank.get(0).vector;
        double topBm25 = bm25Rank.isEmpty() ? 0.0 : bm25Rank.get(0).bm25;
        double topCoverage = top.isEmpty() ? 0.0 : keywordCoverage(qTokens, top.get(0).chunk.getContent());
        // 语料分块数小于 TopK 时所有块都会进榜，RRF 排名分虚高；
        // 需叠加三路绝对相关性信号同时偏弱才拒答，阈值由离线评测集标定。
        boolean weakEvidence = topVector < cfg.getVectorFloor()
                && topBm25 < cfg.getBm25Floor()
                && topCoverage < cfg.getCoverageFloor();
        boolean refused = top.isEmpty() || topScore < cfg.getRefuseThreshold() || weakEvidence;

        List<ZrRetrievedChunk> result = new ArrayList<>();
        for (int i = 0; i < top.size(); i++) {
            Scored s = top.get(i);
            KbChunk c = s.chunk;
            KbDocument doc = docMap.get(c.getDocumentId());
            ZrRetrievedChunk item = new ZrRetrievedChunk();
            item.setChunkId(c.getId());
            item.setDocumentId(c.getDocumentId());
            item.setFileName(doc == null ? "" : doc.getFileName());
            item.setPageNo(c.getPageNo() == null ? 1 : c.getPageNo());
            item.setSectionTitle(c.getSectionTitle());
            item.setContent(c.getContent());
            item.setVectorScore(round(s.vector));
            item.setBm25Score(round(s.bm25));
            item.setRrfScore(round(s.rrf));
            item.setFinalScore(round(s.fusedScore));
            item.setRank(i + 1);
            result.add(item);
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("strategy", mode);
        detail.put("embeddingMs", embMs);
        detail.put("vectorTopK", vectorTop.size());
        detail.put("bm25TopK", bm25Top.size());
        detail.put("topScore", round(topScore));
        detail.put("topVector", round(topVector));
        detail.put("topBm25", round(topBm25));
        detail.put("topCoverage", round(topCoverage));
        detail.put("refuseThreshold", cfg.getRefuseThreshold());
        detail.put("vectorFloor", cfg.getVectorFloor());
        detail.put("bm25Floor", cfg.getBm25Floor());
        detail.put("coverageFloor", cfg.getCoverageFloor());
        detail.put("vectorRankTop5", vectorTop.stream().limit(5)
                .map(s -> Map.of("chunkId", s.chunk.getId(), "score", round(s.vector))).toList());
        detail.put("bm25RankTop5", bm25Top.stream().limit(5)
                .map(s -> Map.of("chunkId", s.chunk.getId(), "score", round(s.bm25))).toList());

        ZrRetrievalResult out = new ZrRetrievalResult();
        out.setStrategy(mode);
        out.setRefused(refused);
        out.setTopScore(round(topScore));
        out.setChunks(refused ? List.of() : result);
        out.setScoreDetail(detail);
        out.setRetrieveMs(System.currentTimeMillis() - start);
        return out;
    }

    private double titleBoost(List<String> qTokens, String title) {
        if (title == null || title.isBlank() || qTokens.isEmpty()) return 0.0;
        String lower = title.toLowerCase(Locale.ROOT);
        int hit = 0;
        for (String t : qTokens) if (lower.contains(t)) hit++;
        return (double) hit / qTokens.size();
    }

    private double keywordCoverage(List<String> qTokens, String content) {
        if (content == null || content.isBlank() || qTokens.isEmpty()) return 0.0;
        String lower = content.toLowerCase(Locale.ROOT);
        int hit = 0;
        for (String t : qTokens) if (lower.contains(t)) hit++;
        return (double) hit / qTokens.size();
    }

    private Map<String, Double> buildIdf(List<KbChunk> chunks) {
        int n = chunks.size();
        Map<String, Integer> df = new HashMap<>();
        for (KbChunk c : chunks) {
            for (String t : new HashSet<>(tokenize(c.getContent()))) {
                df.merge(t, 1, Integer::sum);
            }
        }
        Map<String, Double> idf = new HashMap<>();
        df.forEach((t, count) -> idf.put(t, Math.log(1.0 + (n - count + 0.5) / (count + 0.5))));
        return idf;
    }

    private double bm25(List<String> qTokens, List<String> docTokens, Map<String, Double> idf, double avgDl) {
        if (qTokens.isEmpty() || docTokens.isEmpty()) return 0.0;
        Map<String, Integer> tf = new HashMap<>();
        for (String t : docTokens) tf.merge(t, 1, Integer::sum);
        double k1 = 1.5, b = 0.75;
        double score = 0.0;
        for (String t : qTokens) {
            int f = tf.getOrDefault(t, 0);
            if (f == 0) continue;
            double w = idf.getOrDefault(t, 0.0);
            score += w * (f * (k1 + 1)) / (f + k1 * (1 - b + b * docTokens.size() / Math.max(avgDl, 1.0)));
        }
        return score;
    }

    /** 中文 2-gram + 英文/数字词，零依赖且对中文精确匹配友好。 */
    public static List<String> tokenize(String text) {
        if (text == null) return List.of();
        List<String> tokens = new ArrayList<>();
        String clean = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}./-]+", " ");
        for (String part : clean.split(" ")) {
            if (part.isEmpty()) continue;
            if (part.matches(".*[\\p{IsHan}].*")) {
                for (int i = 0; i + 1 < part.length(); i++) tokens.add(part.substring(i, i + 2));
                if (part.length() == 1) tokens.add(part);
            } else {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private double[] parseEmbedding(String json) {
        try {
            List<Double> list = ZrJson.fromJson(json, List.class);
            double[] v = new double[list.size()];
            for (int i = 0; i < list.size(); i++) v[i] = ((Number) list.get(i)).doubleValue();
            return v;
        } catch (Exception e) {
            return new double[0];
        }
    }

    private double cosine(double[] a, double[] b) {
        int len = Math.min(a.length, b.length);
        if (len == 0) return 0.0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < len; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na > 0 && nb > 0 ? dot / (Math.sqrt(na) * Math.sqrt(nb)) : 0.0;
    }

    private double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static class Scored {
        final KbChunk chunk;
        double vector;
        double bm25;
        double rrf;
        double fusedScore;

        Scored(KbChunk chunk, double vector, double bm25) {
            this.chunk = chunk;
            this.vector = vector;
            this.bm25 = bm25;
        }
    }
}
