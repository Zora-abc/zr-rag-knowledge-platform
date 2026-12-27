package com.zr.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ZrParsedPiece {
    private String content;
    private int pageNo;
    private String sectionTitle;
}
