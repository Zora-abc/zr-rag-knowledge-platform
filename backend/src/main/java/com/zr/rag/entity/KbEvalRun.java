package com.zr.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("kb_eval_run")
public class KbEvalRun {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String runName;
    private String strategy;
    private Integer caseCount;
    @TableField("recall_at_3")
    private BigDecimal recallAt3;
    @TableField("recall_at_5")
    private BigDecimal recallAt5;
    private BigDecimal mrr;
    private BigDecimal citationAccuracy;
    private BigDecimal refusalAccuracy;
    private BigDecimal faithfulness;
    private Integer avgLatencyMs;
    private LocalDateTime createTime;
}
