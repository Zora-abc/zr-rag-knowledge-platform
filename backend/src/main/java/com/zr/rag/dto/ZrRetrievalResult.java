package com.zr.rag.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class ZrRetrievalResult {
    private String strategy;
    private boolean refused;
    private double topScore;
    private List<ZrRetrievedChunk> chunks;
    private Map<String, Object> scoreDetail;
    private long retrieveMs;
}
