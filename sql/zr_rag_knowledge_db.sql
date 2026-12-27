-- 企业文档知识库问答与溯源系统数据库（新建库）
-- MySQL 8.0 / utf8mb4

CREATE DATABASE IF NOT EXISTS zr_rag_knowledge_db
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE zr_rag_knowledge_db;

-- 文档主表
CREATE TABLE IF NOT EXISTS kb_document (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  file_name VARCHAR(255) NOT NULL,
  file_type VARCHAR(20) NOT NULL,
  file_size BIGINT NOT NULL,
  storage_path VARCHAR(500) NOT NULL,
  doc_title VARCHAR(255),
  checksum VARCHAR(64),
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  chunk_count INT DEFAULT 0,
  error_message VARCHAR(500),
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_kb_doc_status (status),
  UNIQUE KEY uk_kb_doc_checksum (checksum)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 分块与向量表
CREATE TABLE IF NOT EXISTS kb_chunk (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  document_id BIGINT NOT NULL,
  chunk_index INT NOT NULL,
  content TEXT NOT NULL,
  content_hash VARCHAR(64) NOT NULL,
  page_no INT DEFAULT 1,
  section_title VARCHAR(255),
  token_count INT DEFAULT 0,
  embedding_model VARCHAR(64) NOT NULL,
  embedding JSON NOT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_kb_chunk_doc (document_id),
  UNIQUE KEY uk_kb_chunk_doc_idx (document_id, chunk_index),
  CONSTRAINT fk_kb_chunk_doc FOREIGN KEY (document_id) REFERENCES kb_document(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 问答日志
CREATE TABLE IF NOT EXISTS kb_query_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  question TEXT NOT NULL,
  answer TEXT,
  refused TINYINT DEFAULT 0,
  hit_count INT DEFAULT 0,
  retrieved_chunk_ids VARCHAR(255),
  score_detail JSON,
  embedding_ms INT,
  retrieve_ms INT,
  generate_ms INT,
  model VARCHAR(64),
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_kb_qlog_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评测用例集
CREATE TABLE IF NOT EXISTS kb_eval_case (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  question TEXT NOT NULL,
  category VARCHAR(40),
  gold_chunk_ids VARCHAR(255),
  must_contain VARCHAR(500),
  should_refuse TINYINT DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评测批次汇总
CREATE TABLE IF NOT EXISTS kb_eval_run (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_name VARCHAR(100) NOT NULL,
  strategy VARCHAR(40) NOT NULL,
  case_count INT NOT NULL,
  recall_at_3 DECIMAL(5,4),
  recall_at_5 DECIMAL(5,4),
  mrr DECIMAL(5,4),
  citation_accuracy DECIMAL(5,4),
  refusal_accuracy DECIMAL(5,4),
  faithfulness DECIMAL(5,4),
  avg_latency_ms INT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评测明细
CREATE TABLE IF NOT EXISTS kb_eval_result (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id BIGINT NOT NULL,
  case_id BIGINT NOT NULL,
  hit TINYINT,
  hit_rank INT,
  citation_ok TINYINT,
  refusal_ok TINYINT,
  faithful TINYINT,
  answer_text TEXT,
  INDEX idx_kb_evres_run (run_id),
  CONSTRAINT fk_kb_evres_run FOREIGN KEY (run_id) REFERENCES kb_eval_run(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
