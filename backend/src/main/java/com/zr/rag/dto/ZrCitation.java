package com.zr.rag.dto;

import lombok.Data;

@Data
public class ZrCitation {
    private int index;
    private Long chunkId;
    private String fileName;
    private int pageNo;
    private String sectionTitle;
    private String excerpt;
}
