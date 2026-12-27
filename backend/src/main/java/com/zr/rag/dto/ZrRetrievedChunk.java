package com.zr.rag.dto;

import lombok.Data;

@Data
public class ZrRetrievedChunk {
    private Long chunkId;
    private Long documentId;
    private String fileName;
    private int pageNo;
    private String sectionTitle;
    private String content;
    private double vectorScore;
    private double bm25Score;
    private double rrfScore;
    private double finalScore;
    private int rank;
}
