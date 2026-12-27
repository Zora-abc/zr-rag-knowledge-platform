package com.zr.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zr.rag.common.ErrorCode;
import com.zr.rag.common.ZrBizException;
import com.zr.rag.common.ZrJson;
import com.zr.rag.dto.ZrAskRequest;
import com.zr.rag.dto.ZrAskResponse;
import com.zr.rag.dto.ZrCitation;
import com.zr.rag.dto.ZrRetrievedChunk;
import com.zr.rag.entity.KbEvalCase;
import com.zr.rag.entity.KbEvalResult;
import com.zr.rag.entity.KbEvalRun;
import com.zr.rag.mapper.KbEvalCaseMapper;
import com.zr.rag.mapper.KbEvalResultMapper;
import com.zr.rag.mapper.KbEvalRunMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 离线评测：同一评测集跑多策略对照，落库批次汇总与逐条明细。 */
@Service
public class ZrEvalService {
    private static final List<String> STRATEGIES = List.of("VECTOR", "HYBRID", "HYBRID_RERANK");
    private static final Set<String> ALLOWED_STRATEGIES = Set.copyOf(STRATEGIES);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private final KbEvalCaseMapper caseMapper;
    private final KbEvalRunMapper runMapper;
    private final KbEvalResultMapper resultMapper;
    private final ZrRagService ragService;

    public ZrEvalService(KbEvalCaseMapper caseMapper, KbEvalRunMapper runMapper,
                         KbEvalResultMapper resultMapper, ZrRagService ragService) {
        this.caseMapper = caseMapper;
        this.runMapper = runMapper;
        this.resultMapper = resultMapper;
        this.ragService = ragService;
    }

    public List<KbEvalCase> listCases() {
        List<KbEvalCase> cases = caseMapper.selectList(new LambdaQueryWrapper<KbEvalCase>()
                .orderByAsc(KbEvalCase::getId));
        if (cases.isEmpty()) {
            importCases(null);
            cases = caseMapper.selectList(new LambdaQueryWrapper<KbEvalCase>()
                    .orderByAsc(KbEvalCase::getId));
        }
        return cases;
    }

    @Transactional
    public int importCases(String jsonArray) {
        String raw = jsonArray;
        if (raw == null || raw.isBlank()) {
            List<Path> candidates = new ArrayList<>();
            String custom = System.getenv("ZR_EVAL_CASES_PATH");
            if (custom != null && !custom.isBlank()) candidates.add(Paths.get(custom));
            candidates.add(Paths.get("docs", "eval_cases.json").toAbsolutePath());
            candidates.add(Paths.get("..", "docs", "eval_cases.json").toAbsolutePath().normalize());
            Path found = candidates.stream().filter(Files::exists).findFirst().orElse(null);
            if (found == null) {
                throw new ZrBizException(ErrorCode.NOT_FOUND, "评测集文件不存在，请先上传评测用例");
            }
            try {
                raw = Files.readString(found, StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new ZrBizException(ErrorCode.INTERNAL_ERROR, "读取评测集失败: " + e.getMessage());
            }
        }
        List<Map<String, Object>> items;
        try {
            items = Arrays.asList(ZrJson.fromJson(raw, Map[].class));
        } catch (Exception e) {
            throw new ZrBizException(ErrorCode.BAD_REQUEST, "评测集 JSON 格式错误，应为对象数组");
        }
        if (items.isEmpty()) throw new ZrBizException(ErrorCode.BAD_REQUEST, "评测集为空");

        caseMapper.delete(new LambdaQueryWrapper<>());
        for (Map<String, Object> item : items) {
            KbEvalCase c = new KbEvalCase();
            c.setQuestion(String.valueOf(item.getOrDefault("question", "")));
            c.setCategory(String.valueOf(item.getOrDefault("category", "未分类")));
            Object gold = item.get("gold_keywords");
            Object must = item.get("must_contain");
            c.setGoldChunkIds(gold == null ? "[]" : ZrJson.toJson(gold));
            c.setMustContain(must == null ? "[]" : ZrJson.toJson(must));
            c.setShouldRefuse(item.get("should_refuse") != null
                    && "1".equals(String.valueOf(item.get("should_refuse"))) ? 1 : 0);
            if (c.getQuestion().isBlank()) continue;
            caseMapper.insert(c);
        }
        return Math.toIntExact(caseMapper.selectCount(new LambdaQueryWrapper<>()));
    }

    /** strategy 为空或 ALL 时跑三策略对照，否则跑单策略。 */
    public List<KbEvalRun> run(String strategy) {
        List<KbEvalCase> cases = listCases();
        if (cases.isEmpty()) throw new ZrBizException(ErrorCode.BAD_REQUEST, "评测集为空");
        List<String> targets;
        if (strategy == null || strategy.isBlank() || "ALL".equalsIgnoreCase(strategy)) {
            targets = STRATEGIES;
        } else {
            String upper = strategy.toUpperCase(java.util.Locale.ROOT);
            if (!ALLOWED_STRATEGIES.contains(upper)) {
                throw new ZrBizException(ErrorCode.BAD_REQUEST, "不支持的检索策略: " + strategy);
            }
            targets = List.of(upper);
        }

        List<KbEvalRun> results = new ArrayList<>();
        String stamp = LocalDateTime.now().format(TS);
        for (String s : targets) {
            results.add(runOne(s, cases, stamp));
        }
        return results;
    }

    @Transactional
    public KbEvalRun runOne(String strategy, List<KbEvalCase> cases, String stamp) {
        List<Row> rows = new ArrayList<>();
        for (KbEvalCase c : cases) {
            ZrAskRequest req = new ZrAskRequest();
            req.setQuestion(c.getQuestion());
            req.setStrategy(strategy);
            ZrAskResponse resp = ragService.ask(req);
            rows.add(evaluate(c, resp));
        }

        KbEvalRun run = new KbEvalRun();
        run.setRunName("评测 " + stamp);
        run.setStrategy(strategy);
        run.setCaseCount(cases.size());
        run.setRecallAt3(ratio(rows, r -> r.hit3));
        run.setRecallAt5(ratio(rows, r -> r.hit5));
        run.setMrr(mrr(rows));
        run.setCitationAccuracy(ratioNullable(rows, r -> r.citationOk));
        run.setRefusalAccuracy(ratio(rows, r -> r.refusalOk));
        run.setFaithfulness(ratioNullable(rows, r -> r.faithful));
        run.setAvgLatencyMs((int) Math.round(rows.stream().mapToInt(r -> r.latency).average().orElse(0)));
        runMapper.insert(run);

        for (int i = 0; i < cases.size(); i++) {
            Row r = rows.get(i);
            KbEvalResult er = new KbEvalResult();
            er.setRunId(run.getId());
            er.setCaseId(cases.get(i).getId());
            er.setHit(r.rank != null && r.rank <= 3 ? 1 : 0);
            er.setHitRank(r.rank);
            er.setCitationOk(r.citationOk);
            er.setRefusalOk(r.refusalOk ? 1 : 0);
            er.setFaithful(r.faithful);
            er.setAnswerText(r.answer == null ? "" : r.answer.substring(0, Math.min(500, r.answer.length())));
            resultMapper.insert(er);
        }
        return run;
    }

    private Row evaluate(KbEvalCase c, ZrAskResponse resp) {
        List<String> gold = parseArray(c.getGoldChunkIds());
        List<String> must = parseArray(c.getMustContain());
        boolean shouldRefuse = c.getShouldRefuse() != null && c.getShouldRefuse() == 1;
        List<ZrRetrievedChunk> chunks = resp.getRetrieved() == null ? List.of() : resp.getRetrieved();
        List<ZrCitation> citations = resp.getCitations() == null ? List.of() : resp.getCitations();
        String answer = resp.getAnswer() == null ? "" : resp.getAnswer();

        Integer rank = null;
        if (!gold.isEmpty() && !shouldRefuse) {
            for (int i = 0; i < chunks.size(); i++) {
                if (chunkHitGold(chunks.get(i), gold)) {
                    rank = i + 1;
                    break;
                }
            }
        }
        Integer citationOk = null;
        if (!shouldRefuse && !resp.isRefused() && !citations.isEmpty()) {
            boolean any = false;
            for (ZrCitation cite : citations) {
                int idx = cite.getIndex();
                if (idx < 1 || idx > chunks.size()) continue;
                String content = chunks.get(idx - 1).getContent() == null ? "" : chunks.get(idx - 1).getContent();
                for (String k : gold) {
                    if (content.contains(k)) { any = true; break; }
                }
            }
            citationOk = any ? 1 : 0;
        }
        Integer faithful = shouldRefuse ? null : (must.stream().allMatch(answer::contains) ? 1 : 0);
        int latency = resp.getDebug() == null ? 0
                : ((Number) resp.getDebug().getOrDefault("totalMs", 0)).intValue();
        Row r = new Row();
        r.hit3 = rank != null && rank <= 3;
        r.hit5 = rank != null && rank <= 5;
        r.rank = rank;
        r.citationOk = citationOk;
        r.refusalOk = resp.isRefused() == shouldRefuse;
        r.faithful = faithful;
        r.latency = latency;
        r.answer = answer;
        return r;
    }

    private boolean chunkHitGold(ZrRetrievedChunk chunk, List<String> gold) {
        String content = chunk.getContent() == null ? "" : chunk.getContent();
        int hits = 0;
        for (String k : gold) {
            if (content.contains(k)) hits++;
        }
        return hits >= (int) Math.ceil(gold.size() / 2.0);
    }

    private BigDecimal ratio(List<Row> rows, java.util.function.Function<Row, Boolean> fn) {
        List<Boolean> values = new ArrayList<>();
        for (Row r : rows) {
            Boolean v = fn.apply(r);
            if (v != null) values.add(v);
        }
        if (values.isEmpty()) return BigDecimal.ZERO;
        long yes = values.stream().filter(Boolean::booleanValue).count();
        return BigDecimal.valueOf(yes * 1.0 / values.size()).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal ratioNullable(List<Row> rows, java.util.function.Function<Row, Integer> fn) {
        List<Integer> values = new ArrayList<>();
        for (Row r : rows) {
            Integer v = fn.apply(r);
            if (v != null) values.add(v);
        }
        if (values.isEmpty()) return BigDecimal.ZERO;
        long yes = values.stream().filter(v -> v == 1).count();
        return BigDecimal.valueOf(yes * 1.0 / values.size()).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal mrr(List<Row> rows) {
        double sum = 0;
        int n = 0;
        for (Row r : rows) {
            if (r.rank != null) { sum += 1.0 / r.rank; n++; }
        }
        return n == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(sum / n).setScale(4, RoundingMode.HALF_UP);
    }

    private List<String> parseArray(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            String[] arr = ZrJson.fromJson(json, String[].class);
            return arr == null ? List.of() : Arrays.asList(arr);
        } catch (Exception e) {
            return List.of();
        }
    }

    public Page<KbEvalRun> listRuns(long page, long size) {
        return runMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KbEvalRun>().orderByDesc(KbEvalRun::getId));
    }

    public Map<String, Object> runDetail(Long runId) {
        KbEvalRun run = runMapper.selectById(runId);
        if (run == null) throw new ZrBizException(ErrorCode.NOT_FOUND, "评测批次不存在");
        List<KbEvalResult> results = resultMapper.selectList(new LambdaQueryWrapper<KbEvalResult>()
                .eq(KbEvalResult::getRunId, runId).orderByAsc(KbEvalResult::getId));
        Map<Long, KbEvalCase> caseMap = new LinkedHashMap<>();
        for (KbEvalCase c : listCases()) caseMap.put(c.getId(), c);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (KbEvalResult er : results) {
            KbEvalCase c = caseMap.get(er.getCaseId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", er.getId());
            m.put("caseId", er.getCaseId());
            m.put("question", c == null ? "" : c.getQuestion());
            m.put("category", c == null ? "" : c.getCategory());
            m.put("shouldRefuse", c != null && c.getShouldRefuse() != null && c.getShouldRefuse() == 1);
            m.put("hit", er.getHit());
            m.put("hitRank", er.getHitRank());
            m.put("citationOk", er.getCitationOk());
            m.put("refusalOk", er.getRefusalOk());
            m.put("faithful", er.getFaithful());
            m.put("answerText", er.getAnswerText());
            rows.add(m);
        }
        return Map.of("run", run, "results", rows);
    }

    private static class Row {
        boolean hit3;
        boolean hit5;
        Integer rank;
        Integer citationOk;
        boolean refusalOk;
        Integer faithful;
        int latency;
        String answer;
    }
}
