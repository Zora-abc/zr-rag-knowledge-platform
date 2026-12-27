package com.zr.rag;

import com.zr.rag.config.ZrProperties;
import com.zr.rag.dto.ZrChunkItem;
import com.zr.rag.dto.ZrParsedPiece;
import com.zr.rag.service.ZrChunker;
import com.zr.rag.service.ZrEmbeddingClient;
import com.zr.rag.service.ZrHybridRetriever;
import com.zr.rag.service.ZrLlmClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ZrRagCoreTest {

    private ZrProperties props() {
        return new ZrProperties();
    }

    @Test
    void chunkerPreservesMetadataAndSplitsBySection() {
        ZrChunker chunker = new ZrChunker(props());
        List<ZrParsedPiece> pieces = List.of(
                new ZrParsedPiece("第一章内容 ".repeat(40), 1, "第一章"),
                new ZrParsedPiece("第二章内容 ".repeat(40), 2, "第二章")
        );
        List<ZrChunkItem> chunks = chunker.split(pieces);
        assertTrue(chunks.size() >= 2, "长文档应切出多个分块");
        assertTrue(chunks.stream().anyMatch(c -> "第一章".equals(c.getSectionTitle())));
        assertTrue(chunks.stream().anyMatch(c -> "第二章".equals(c.getSectionTitle())));
        assertTrue(chunks.stream().anyMatch(c -> c.getPageNo() == 2));
        assertTrue(chunks.get(0).getContentHash().length() == 64);
    }

    @Test
    void tokenizerHandlesChineseBigramsAndEnglishWords() {
        List<String> tokens = ZrHybridRetriever.tokenize("采购订单 GB/T 2828.1 验收");
        assertTrue(tokens.contains("采购"));
        assertTrue(tokens.contains("购订"));
        assertTrue(tokens.contains("gb/t"));
        assertTrue(tokens.contains("2828.1"));
    }

    @Test
    void localEmbeddingIsDeterministicAndSemanticallyOrdered() {
        ZrEmbeddingClient client = new ZrEmbeddingClient(props());
        double[] a = client.localEmbed("供应商准入评审周期");
        double[] b = client.localEmbed("供应商准入评审周期");
        double[] c = client.localEmbed("员工食堂午餐菜单");
        assertArrayEquals(a, b, "相同文本向量必须确定");
        assertTrue(cosine(a, a) > cosine(a, c), "相关文本余弦相似度应高于无关文本");
    }

    @Test
    void citationSanitizerRemovesOutOfRangeAndRefusesWhenNoneValid() {
        ZrLlmClient client = new ZrLlmClient(props());
        assertEquals("依据 [1] 与 [2]。", client.sanitizeCitations("依据 [1] 与 [2][9]。", 3));
        assertTrue(client.sanitizeCitations("完全无引用", 3).contains("未找到相关内容"));
    }

    @Test
    void llmRefusesWhenNoSources() {
        ZrLlmClient client = new ZrLlmClient(props());
        assertTrue(client.generate("任意问题", List.of()).contains("未找到相关内容"));
    }

    private double cosine(double[] a, double[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
