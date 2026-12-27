package com.zr.rag.service;

import com.zr.rag.config.ZrProperties;
import com.zr.rag.dto.ZrChunkItem;
import com.zr.rag.dto.ZrParsedPiece;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * 按标题/段落优先分块，保留页码与章节标题，支持 overlap 防止语义断裂。
 */
@Component
public class ZrChunker {
    private final ZrProperties properties;

    public ZrChunker(ZrProperties properties) {
        this.properties = properties;
    }

    public List<ZrChunkItem> split(List<ZrParsedPiece> pieces) {
        int maxChars = properties.getRetrieval().getChunkMaxChars();
        int overlap = properties.getRetrieval().getChunkOverlap();
        List<ZrChunkItem> chunks = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        int pageNo = 1;
        String sectionTitle = null;
        int index = 0;

        for (ZrParsedPiece piece : pieces) {
            String text = piece.getContent();
            if (text == null || text.isBlank()) continue;

            // 新章节优先切块，避免跨章节混块
            if (!buffer.isEmpty() && piece.getSectionTitle() != null
                    && !piece.getSectionTitle().equals(sectionTitle)) {
                index = flush(buffer, pageNo, sectionTitle, maxChars, overlap, chunks, index);
                sectionTitle = piece.getSectionTitle();
                pageNo = piece.getPageNo();
            }
            if (buffer.isEmpty()) {
                pageNo = piece.getPageNo();
                sectionTitle = piece.getSectionTitle();
            }

            if (text.length() > maxChars) {
                if (!buffer.isEmpty()) {
                    index = flush(buffer, pageNo, sectionTitle, maxChars, overlap, chunks, index);
                }
                for (int start = 0; start < text.length(); start += maxChars - overlap) {
                    int end = Math.min(text.length(), start + maxChars);
                    String part = text.substring(start, end);
                    chunks.add(build(index++, part, piece.getPageNo(), piece.getSectionTitle()));
                    if (end == text.length()) break;
                }
                buffer.setLength(0);
                continue;
            }

            if (buffer.length() + text.length() + 1 > maxChars) {
                index = flush(buffer, pageNo, sectionTitle, maxChars, overlap, chunks, index);
                sectionTitle = piece.getSectionTitle();
                pageNo = piece.getPageNo();
            }
            if (!buffer.isEmpty()) buffer.append('\n');
            buffer.append(text);
        }
        if (!buffer.isEmpty()) {
            flush(buffer, pageNo, sectionTitle, maxChars, overlap, chunks, index);
        }
        return chunks;
    }

    private int flush(StringBuilder buffer, int pageNo, String sectionTitle, int maxChars,
                      int overlap, List<ZrChunkItem> chunks, int index) {
        String content = buffer.toString().trim();
        chunks.add(build(index, content, pageNo, sectionTitle));
        int keep = Math.min(overlap, content.length() / 3);
        String tail = keep > 0 ? content.substring(content.length() - keep) : "";
        buffer.setLength(0);
        buffer.append(tail);
        return index + 1;
    }

    private ZrChunkItem build(int index, String content, int pageNo, String sectionTitle) {
        return new ZrChunkItem(index, content, sha256(content), pageNo, sectionTitle, estimateTokens(content));
    }

    private int estimateTokens(String text) {
        int cjk = 0, other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
            else if (!Character.isWhitespace(c)) other++;
        }
        return cjk + (other + 3) / 4;
    }

    private String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }
}
