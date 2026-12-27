package com.zr.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("kb_query_log")
public class KbQueryLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String question;
    private String answer;
    private Integer refused;
    private Integer hitCount;
    private String retrievedChunkIds;
    private String scoreDetail;
    private Integer embeddingMs;
    private Integer retrieveMs;
    private Integer generateMs;
    private String model;
    private LocalDateTime createTime;
}
