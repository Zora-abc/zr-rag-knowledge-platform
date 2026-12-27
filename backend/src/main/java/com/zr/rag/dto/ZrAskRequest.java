package com.zr.rag.dto;

import lombok.Data;

@Data
public class ZrAskRequest {
    private String question;
    private String strategy;
}
