package com.zr.rag.service;

import com.zr.rag.common.ErrorCode;
import com.zr.rag.common.ZrBizException;
import com.zr.rag.dto.ZrParsedPiece;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 文档解析：PDF / DOCX / MD / TXT，保留页码与章节标题元数据。
 */
@Component
public class ZrDocParser {

    public List<ZrParsedPiece> parse(File file, String fileType) {
        try {
            return switch (fileType.toUpperCase(Locale.ROOT)) {
                case "PDF" -> parsePdf(file);
                case "DOCX" -> parseDocx(file);
                case "MD", "TXT" -> parseText(file, fileType);
                default -> throw new ZrBizException(ErrorCode.UNSUPPORTED_FILE);
            };
        } catch (ZrBizException e) {
            throw e;
        } catch (Exception e) {
            throw new ZrBizException(ErrorCode.PARSE_FAILED, "文档解析失败: " + e.getMessage());
        }
    }

    private List<ZrParsedPiece> parsePdf(File file) throws IOException {
        List<ZrParsedPiece> pieces = new ArrayList<>();
        try (PDDocument doc = LoaderHelper.load(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            int pages = doc.getNumberOfPages();
            for (int p = 1; p <= pages; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String text = stripper.getText(doc);
                String cleaned = normalize(text);
                if (!cleaned.isEmpty()) {
                    pieces.add(new ZrParsedPiece(cleaned, p, null));
                }
            }
        }
        return pieces;
    }

    private List<ZrParsedPiece> parseDocx(File file) throws IOException {
        List<ZrParsedPiece> pieces = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(Files.newInputStream(file.toPath()))) {
            String title = null;
            for (XWPFParagraph paragraph : doc.getParagraphs()) {
                String text = normalize(paragraph.getText());
                if (text.isEmpty()) {
                    continue;
                }
                String style = paragraph.getStyle() == null ? "" : paragraph.getStyle();
                if (style.toLowerCase(Locale.ROOT).contains("heading") || style.contains("标题")) {
                    title = text;
                }
                pieces.add(new ZrParsedPiece(text, 1, title));
            }
        }
        return pieces;
    }

    private List<ZrParsedPiece> parseText(File file, String fileType) throws IOException {
        String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        // 简单编码兜底：UTF-8 出现大量替换符时尝试 GBK
        int replacement = 0;
        for (int i = 0; i < content.length(); i++) {
            if (content.charAt(i) == '\uFFFD') replacement++;
        }
        if (replacement > 3) {
            content = new String(Files.readAllBytes(file.toPath()), java.nio.charset.Charset.forName("GBK"));
        }
        List<ZrParsedPiece> pieces = new ArrayList<>();
        String title = null;
        StringBuilder buffer = new StringBuilder();
        for (String line : content.split("\\R")) {
            String trimmed = line.trim();
            if ("MD".equals(fileType) && trimmed.startsWith("#")) {
                if (!buffer.isEmpty()) {
                    pieces.add(new ZrParsedPiece(normalize(buffer.toString()), 1, title));
                    buffer.setLength(0);
                }
                title = trimmed.replaceFirst("^#+\\s*", "");
                continue;
            }
            if (trimmed.isEmpty()) {
                if (!buffer.isEmpty()) {
                    pieces.add(new ZrParsedPiece(normalize(buffer.toString()), 1, title));
                    buffer.setLength(0);
                }
            } else {
                if (!buffer.isEmpty()) buffer.append('\n');
                buffer.append(trimmed);
            }
        }
        if (!buffer.isEmpty()) {
            pieces.add(new ZrParsedPiece(normalize(buffer.toString()), 1, title));
        }
        return pieces;
    }

    private String normalize(String text) {
        if (text == null) return "";
        return text.replace("\r", "")
                .replace("\u0000", "")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private static final class LoaderHelper {
        static PDDocument load(File file) throws IOException {
            return PDDocument.load(file);
        }
    }
}
