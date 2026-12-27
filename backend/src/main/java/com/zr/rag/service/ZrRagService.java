package com.zr.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zr.rag.common.ErrorCode;
import com.zr.rag.common.ZrBizException;
import com.zr.rag.common.ZrJson;
import com.zr.rag.config.ZrProperties;
import com.zr.rag.dto.ZrAskRequest;
import com.zr.rag.dto.ZrAskResponse;
import com.zr.rag.dto.ZrChunkItem;
import com.zr.rag.dto.ZrCitation;
import com.zr.rag.dto.ZrParsedPiece;
import com.zr.rag.dto.ZrRetrievalResult;
import com.zr.rag.dto.ZrRetrievedChunk;
import com.zr.rag.dto.ZrSearchResponse;
import com.zr.rag.entity.KbChunk;
import com.zr.rag.entity.KbDocument;
import com.zr.rag.entity.KbEvalRun;
import com.zr.rag.entity.KbQueryLog;
import com.zr.rag.mapper.KbChunkMapper;
import com.zr.rag.mapper.KbDocumentMapper;
import com.zr.rag.mapper.KbEvalRunMapper;
import com.zr.rag.mapper.KbQueryLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ZrRagService {
    private static final Set<String> ALLOWED_TYPES = Set.of("PDF", "DOCX", "MD", "TXT");
    private static final Pattern CITATION = Pattern.compile("\\[(\\d+)]");

    private final ZrProperties properties;
    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final KbQueryLogMapper queryLogMapper;
    private final KbEvalRunMapper evalRunMapper;
    private final ZrDocParser docParser;
    private final ZrChunker chunker;
    private final ZrEmbeddingClient embeddingClient;
    private final ZrHybridRetriever retriever;
    private final ZrLlmClient llmClient;

    public ZrRagService(ZrProperties properties, KbDocumentMapper documentMapper,
                        KbChunkMapper chunkMapper, KbQueryLogMapper queryLogMapper,
                        KbEvalRunMapper evalRunMapper, ZrDocParser docParser,
                        ZrChunker chunker, ZrEmbeddingClient embeddingClient,
                        ZrHybridRetriever retriever, ZrLlmClient llmClient) {
        this.properties = properties;
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.queryLogMapper = queryLogMapper;
        this.evalRunMapper = evalRunMapper;
        this.docParser = docParser;
        this.chunker = chunker;
        this.embeddingClient = embeddingClient;
        this.retriever = retriever;
        this.llmClient = llmClient;
    }

    @Transactional
    public KbDocument upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ZrBizException(ErrorCode.BAD_REQUEST, "上传文件不能为空");
        }
        String original = Paths.get(file.getOriginalFilename() == null ? "" : file.getOriginalFilename())
                .getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
        int dot = original.lastIndexOf('.');
        if (dot < 0) throw new ZrBizException(ErrorCode.UNSUPPORTED_FILE);
        String ext = original.substring(dot + 1).toUpperCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(ext)) throw new ZrBizException(ErrorCode.UNSUPPORTED_FILE);
        if (file.getSize() > 10L * 1024 * 1024) throw new ZrBizException(ErrorCode.FILE_TOO_LARGE);

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new ZrBizException(ErrorCode.BAD_REQUEST, "读取上传文件失败");
        }
        checkFileHeader(ext, bytes);
        String checksum = sha256(bytes);

        KbDocument exists = documentMapper.selectOne(new LambdaQueryWrapper<KbDocument>()
                .eq(KbDocument::getChecksum, checksum));
        if (exists != null) {
            exists.setFileName(original); // 幂等返回，不重复入库
            return exists;
        }

        Path uploadDir = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(uploadDir);
        } catch (Exception e) {
            throw new ZrBizException(ErrorCode.INTERNAL_ERROR, "创建上传目录失败");
        }
        String storedName = UUID.randomUUID() + "." + ext.toLowerCase(Locale.ROOT);
        Path dest = uploadDir.resolve(storedName).normalize();
        if (!dest.startsWith(uploadDir)) throw new ZrBizException(ErrorCode.BAD_REQUEST, "非法文件路径");

        KbDocument doc = new KbDocument();
        doc.setFileName(original);
        doc.setFileType(ext);
        doc.setFileSize(file.getSize());
        doc.setStoragePath(dest.toString());
        doc.setDocTitle(original.substring(0, dot));
        doc.setChecksum(checksum);
        doc.setStatus("PARSING");
        documentMapper.insert(doc);

        try {
            Files.write(dest, bytes);
            List<ZrParsedPiece> pieces = docParser.parse(dest.toFile(), ext);
            if (pieces.isEmpty()) throw new ZrBizException(ErrorCode.PARSE_FAILED, "未抽取到有效文本");
            List<ZrChunkItem> items = chunker.split(pieces);
            if (items.isEmpty()) throw new ZrBizException(ErrorCode.PARSE_FAILED, "分块结果为空");

            List<String> texts = items.stream().map(ZrChunkItem::getContent).toList();
            List<double[]> vectors = embeddingClient.embed(texts);
            String modelName = embeddingClient.providerModel();

            for (int i = 0; i < items.size(); i++) {
                ZrChunkItem item = items.get(i);
                KbChunk chunk = new KbChunk();
                chunk.setDocumentId(doc.getId());
                chunk.setChunkIndex(item.getChunkIndex());
                chunk.setContent(item.getContent());
                chunk.setContentHash(item.getContentHash());
                chunk.setPageNo(item.getPageNo());
                chunk.setSectionTitle(item.getSectionTitle());
                chunk.setTokenCount(item.getTokenCount());
                chunk.setEmbeddingModel(modelName);
                chunk.setEmbedding(ZrJson.toJson(vectors.get(i)));
                chunkMapper.insert(chunk);
            }
            doc.setStatus("INDEXED");
            doc.setChunkCount(items.size());
            doc.setErrorMessage(null);
        } catch (Exception e) {
            doc.setStatus("FAILED");
            doc.setErrorMessage(e.getMessage() == null ? "未知错误" : e.getMessage().substring(0, Math.min(400, e.getMessage().length())));
            if (e instanceof ZrBizException ze) throw ze;
            throw new ZrBizException(ErrorCode.PARSE_FAILED, "文档入库失败: " + e.getMessage());
        } finally {
            documentMapper.updateById(doc);
        }
        return doc;
    }

    public Page<KbDocument> listDocuments(long page, long size) {
        return documentMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KbDocument>().orderByDesc(KbDocument::getCreateTime));
    }

    public Map<String, Object> documentDetail(Long id) {
        KbDocument doc = documentMapper.selectById(id);
        if (doc == null) throw new ZrBizException(ErrorCode.NOT_FOUND, "文档不存在");
        List<KbChunk> chunks = chunkMapper.selectList(new LambdaQueryWrapper<KbChunk>()
                .eq(KbChunk::getDocumentId, id)
                .orderByAsc(KbChunk::getChunkIndex));
        return Map.of("document", doc, "chunks", chunks);
    }

    @Transactional
    public void deleteDocument(Long id) {
        if (documentMapper.selectById(id) == null) throw new ZrBizException(ErrorCode.NOT_FOUND, "文档不存在");
        chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocumentId, id));
        documentMapper.deleteById(id);
    }

    public ZrSearchResponse search(String question, String strategy) {
        validateQuestion(question);
        List<KbChunk> chunks = loadAllChunks();
        Map<Long, KbDocument> docMap = loadDocMap();
        ZrRetrievalResult result = retriever.retrieve(question, strategy, chunks, docMap);
        ZrSearchResponse resp = new ZrSearchResponse();
        resp.setStrategy(result.getStrategy());
        resp.setRefused(result.isRefused());
        resp.setTopScore(result.getTopScore());
        resp.setChunks(result.getChunks());
        resp.setScoreDetail(result.getScoreDetail());
        resp.setRetrieveMs(result.getRetrieveMs());
        return resp;
    }

    public ZrAskResponse ask(ZrAskRequest request) {
        validateQuestion(request.getQuestion());
        long start = System.currentTimeMillis();
        List<KbChunk> chunks = loadAllChunks();
        Map<Long, KbDocument> docMap = loadDocMap();
        ZrRetrievalResult result = retriever.retrieve(request.getQuestion(), request.getStrategy(), chunks, docMap);

        long genStart = System.currentTimeMillis();
        String answer;
        if (result.isRefused()) {
            answer = "知识库中未找到相关内容，无法给出有依据的回答。";
        } else {
            answer = llmClient.generate(request.getQuestion(), result.getChunks());
        }
        int genMs = (int) (System.currentTimeMillis() - genStart);

        List<ZrCitation> citations = buildCitations(answer, result.getChunks());
        Map<String, Object> debug = new LinkedHashMap<>(result.getScoreDetail());
        debug.put("generateMs", genMs);
        debug.put("totalMs", System.currentTimeMillis() - start);
        debug.put("embeddingProvider", embeddingClient.providerModel());
        debug.put("llmProvider", llmClient.modelName());

        KbQueryLog log = new KbQueryLog();
        log.setQuestion(request.getQuestion());
        log.setAnswer(answer);
        log.setRefused(result.isRefused() || citations.isEmpty() ? 1 : 0);
        log.setHitCount(result.getChunks().size());
        log.setRetrievedChunkIds(result.getChunks().stream()
                .map(c -> String.valueOf(c.getChunkId())).reduce((a, b) -> a + "," + b).orElse(""));
        log.setScoreDetail(ZrJson.toJson(debug));
        log.setEmbeddingMs(((Number) result.getScoreDetail().get("embeddingMs")).intValue());
        log.setRetrieveMs((int) result.getRetrieveMs());
        log.setGenerateMs(genMs);
        log.setModel(llmClient.modelName());
        queryLogMapper.insert(log);

        ZrAskResponse resp = new ZrAskResponse();
        resp.setAnswer(answer);
        resp.setRefused(result.isRefused() || citations.isEmpty());
        resp.setCitations(citations);
        resp.setRetrieved(result.getChunks());
        resp.setDebug(debug);
        return resp;
    }

    public Page<KbQueryLog> listQueryLogs(long page, long size) {
        return queryLogMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KbQueryLog>().orderByDesc(KbQueryLog::getCreateTime));
    }

    public Map<String, Object> stats() {
        long documents = documentMapper.selectCount(new LambdaQueryWrapper<>());
        long chunks = chunkMapper.selectCount(new LambdaQueryWrapper<>());
        long queries = queryLogMapper.selectCount(new LambdaQueryWrapper<>());
        long refused = queryLogMapper.selectCount(new LambdaQueryWrapper<KbQueryLog>()
                .eq(KbQueryLog::getRefused, 1));
        List<KbQueryLog> logs = queryLogMapper.selectList(new LambdaQueryWrapper<KbQueryLog>()
                .select(KbQueryLog::getEmbeddingMs, KbQueryLog::getRetrieveMs, KbQueryLog::getGenerateMs));
        double avgMs = logs.stream()
                .mapToInt(l -> (l.getEmbeddingMs() == null ? 0 : l.getEmbeddingMs())
                        + (l.getRetrieveMs() == null ? 0 : l.getRetrieveMs())
                        + (l.getGenerateMs() == null ? 0 : l.getGenerateMs()))
                .average().orElse(0.0);
        Map<String, Object> stats = new HashMap<>();
        stats.put("documents", documents);
        stats.put("chunks", chunks);
        stats.put("queries", queries);
        stats.put("refused", refused);
        stats.put("refusalRate", queries == 0 ? 0.0 : Math.round(refused * 10000.0 / queries) / 10000.0);
        stats.put("avgLatencyMs", (int) Math.round(avgMs));
        stats.put("bestRecallAt3", evalRunMapper.selectList(new LambdaQueryWrapper<KbEvalRun>()
                .orderByDesc(KbEvalRun::getRecallAt3)).stream().findFirst()
                .map(KbEvalRun::getRecallAt3).orElse(null));
        stats.put("embeddingProvider", embeddingClient.providerModel());
        stats.put("llmProvider", llmClient.modelName());
        return stats;
    }

    private List<KbChunk> loadAllChunks() {
        return chunkMapper.selectList(new LambdaQueryWrapper<KbChunk>()
                .orderByAsc(KbChunk::getDocumentId, KbChunk::getChunkIndex));
    }

    private Map<Long, KbDocument> loadDocMap() {
        Map<Long, KbDocument> map = new HashMap<>();
        for (KbDocument doc : documentMapper.selectList(new LambdaQueryWrapper<>())) {
            map.put(doc.getId(), doc);
        }
        return map;
    }

    private List<ZrCitation> buildCitations(String answer, List<ZrRetrievedChunk> chunks) {
        Set<Integer> used = new HashSet<>();
        Matcher m = CITATION.matcher(answer == null ? "" : answer);
        while (m.find()) used.add(Integer.parseInt(m.group(1)));
        List<ZrCitation> citations = new ArrayList<>();
        for (int idx : used) {
            if (idx < 1 || idx > chunks.size()) continue;
            ZrRetrievedChunk c = chunks.get(idx - 1);
            ZrCitation citation = new ZrCitation();
            citation.setIndex(idx);
            citation.setChunkId(c.getChunkId());
            citation.setFileName(c.getFileName());
            citation.setPageNo(c.getPageNo());
            citation.setSectionTitle(c.getSectionTitle());
            citation.setExcerpt(c.getContent().substring(0, Math.min(180, c.getContent().length())));
            citations.add(citation);
        }
        return citations;
    }

    private void validateQuestion(String q) {
        if (q == null || q.isBlank()) throw new ZrBizException(ErrorCode.BAD_REQUEST, "问题不能为空");
        if (q.length() > 500) throw new ZrBizException(ErrorCode.BAD_REQUEST, "问题长度不能超过 500 字");
    }

    private void checkFileHeader(String ext, byte[] bytes) {
        if (ext.equals("PDF") && (bytes.length < 4 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F')) {
            throw new ZrBizException(ErrorCode.UNSUPPORTED_FILE, "文件内容不是有效的 PDF");
        }
        if (ext.equals("DOCX") && (bytes.length < 2 || bytes[0] != 'P' || bytes[1] != 'K')) {
            throw new ZrBizException(ErrorCode.UNSUPPORTED_FILE, "文件内容不是有效的 DOCX");
        }
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return UUID.randomUUID().toString();
        }
    }
}
