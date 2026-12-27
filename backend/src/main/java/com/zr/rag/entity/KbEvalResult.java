package com.zr.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("kb_eval_result")
public class KbEvalResult {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long runId;
    private Long caseId;
    private Integer hit;
    private Integer hitRank;
    private Integer citationOk;
    private Integer refusalOk;
    private Integer faithful;
    private String answerText;
}
