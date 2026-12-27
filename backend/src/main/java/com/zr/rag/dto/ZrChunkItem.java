package com.zr.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ZrChunkItem {
    private int chunkIndex;
    private String content;
    private String contentHash;
    private int pageNo;
    private String sectionTitle;
    private int tokenCount;
}
