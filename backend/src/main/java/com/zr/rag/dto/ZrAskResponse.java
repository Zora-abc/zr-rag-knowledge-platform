package com.zr.rag.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class ZrAskResponse {
    private String answer;
    private boolean refused;
    private List<ZrCitation> citations;
    private List<ZrRetrievedChunk> retrieved;
    private Map<String, Object> debug;
}
