package com.zr.rag.controller;

import com.zr.rag.common.ZrResult;
import com.zr.rag.dto.ZrAskRequest;
import com.zr.rag.dto.ZrAskResponse;
import com.zr.rag.dto.ZrSearchResponse;
import com.zr.rag.entity.KbDocument;
import com.zr.rag.entity.KbQueryLog;
import com.zr.rag.service.ZrEvalService;
import com.zr.rag.service.ZrRagService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class KbController {
    private final ZrRagService ragService;
    private final ZrEvalService evalService;

    public KbController(ZrRagService ragService, ZrEvalService evalService) {
        this.ragService = ragService;
        this.evalService = evalService;
    }

    @GetMapping("/health")
    public ZrResult<Map<String, Object>> health() {
        return ZrResult.ok(Map.of("status", "UP", "module", "knowledge-base-qa"));
    }

    @PostMapping("/kb/documents")
    public ZrResult<KbDocument> upload(@RequestParam("file") MultipartFile file) {
        return ZrResult.ok(ragService.upload(file));
    }

    @GetMapping("/kb/documents")
    public ZrResult<?> listDocuments(@RequestParam(defaultValue = "1") long page,
                                     @RequestParam(defaultValue = "20") long size) {
        return ZrResult.ok(ragService.listDocuments(page, size));
    }

    @GetMapping("/kb/documents/{id}")
    public ZrResult<Map<String, Object>> documentDetail(@PathVariable Long id) {
        return ZrResult.ok(ragService.documentDetail(id));
    }

    @DeleteMapping("/kb/documents/{id}")
    public ZrResult<Void> deleteDocument(@PathVariable Long id) {
        ragService.deleteDocument(id);
        return ZrResult.ok();
    }

    @PostMapping("/kb/search")
    public ZrResult<ZrSearchResponse> search(@RequestBody ZrAskRequest request) {
        return ZrResult.ok(ragService.search(request.getQuestion(), request.getStrategy()));
    }

    @PostMapping("/kb/ask")
    public ZrResult<ZrAskResponse> ask(@RequestBody ZrAskRequest request) {
        return ZrResult.ok(ragService.ask(request));
    }

    @GetMapping("/kb/query-logs")
    public ZrResult<?> queryLogs(@RequestParam(defaultValue = "1") long page,
                                 @RequestParam(defaultValue = "20") long size) {
        return ZrResult.ok(ragService.listQueryLogs(page, size));
    }

    @GetMapping("/kb/stats")
    public ZrResult<Map<String, Object>> stats() {
        return ZrResult.ok(ragService.stats());
    }

    @GetMapping("/kb/eval/cases")
    public ZrResult<?> evalCases() {
        return ZrResult.ok(evalService.listCases());
    }

    @PostMapping("/kb/eval/import")
    public ZrResult<Integer> evalImport(@RequestBody(required = false) String jsonArray) {
        return ZrResult.ok(evalService.importCases(jsonArray));
    }

    @PostMapping("/kb/eval/run")
    public ZrResult<?> evalRun(@RequestBody(required = false) Map<String, Object> body) {
        String strategy = body == null ? null : (String) body.get("strategy");
        return ZrResult.ok(evalService.run(strategy));
    }

    @GetMapping("/kb/eval/runs")
    public ZrResult<?> evalRuns(@RequestParam(defaultValue = "1") long page,
                                @RequestParam(defaultValue = "20") long size) {
        return ZrResult.ok(evalService.listRuns(page, size));
    }

    @GetMapping("/kb/eval/runs/{id}")
    public ZrResult<Map<String, Object>> evalRunDetail(@PathVariable Long id) {
        return ZrResult.ok(evalService.runDetail(id));
    }
}
