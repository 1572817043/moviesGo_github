-- ============================================================
-- AI 模块表结构（项目新增，不影响原有业务表）
-- 执行：mysql -u root -p movie_db < ai_schema.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_provider_config (
    id            INT AUTO_INCREMENT PRIMARY KEY,
    name          VARCHAR(64)  NOT NULL COMMENT '配置名称，如 DeepSeek',
    base_url      VARCHAR(255) NOT NULL COMMENT 'OpenAI 兼容地址，如 https://api.deepseek.com',
    api_key       VARCHAR(512) NOT NULL COMMENT '密钥，AES-256/GCM 密文，enc:v1: 前缀',
    chat_model    VARCHAR(64)  NOT NULL COMMENT '对话模型名',
    embed_model   VARCHAR(64)  DEFAULT NULL COMMENT '向量化模型名，为空表示不支持',
    temperature   DECIMAL(3,2) DEFAULT 0.70,
    max_tokens    INT          DEFAULT 1024,
    timeout_ms    INT          DEFAULT 30000,
    enabled       TINYINT(1)   DEFAULT 1 COMMENT '1 启用 0 停用',
    is_default    TINYINT(1)   DEFAULT 0 COMMENT '1 默认配置',
    remark        VARCHAR(255) DEFAULT NULL,
    create_time   DATETIME     DEFAULT CURRENT_TIMESTAMP,
    update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='模型接入配置';

CREATE TABLE IF NOT EXISTS ai_chat_message (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id  VARCHAR(64) NOT NULL COMMENT '前端生成的会话标识',
    user_id     INT         DEFAULT NULL,
    role        VARCHAR(16) NOT NULL COMMENT 'user / assistant / tool',
    content     TEXT,
    tokens      INT         DEFAULT 0,
    create_time DATETIME    DEFAULT CURRENT_TIMESTAMP,
    KEY idx_session (session_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='AI 多轮对话记录';

CREATE TABLE IF NOT EXISTS movie_ai_summary (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    movie_id     INT      NOT NULL,
    summary_text TEXT     COMMENT '结构化摘要 JSON 的字符串形式',
    review_count INT      DEFAULT 0 COMMENT '生成时的评论条数',
    model        VARCHAR(64) DEFAULT NULL,
    expire_time  DATETIME DEFAULT NULL,
    create_time  DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_movie (movie_id),
    KEY idx_expire (expire_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='影评摘要缓存';

CREATE TABLE IF NOT EXISTS kb_chunk (
    id          INT AUTO_INCREMENT PRIMARY KEY,
    doc_name    VARCHAR(128) NOT NULL COMMENT '来源文档名',
    heading     VARCHAR(128) DEFAULT NULL COMMENT '条款标题',
    chunk_index INT          NOT NULL,
    content     TEXT         NOT NULL,
    embedding   LONGTEXT     COMMENT '向量 JSON 数组（预留）',
    create_time DATETIME     DEFAULT CURRENT_TIMESTAMP,
    KEY idx_doc (doc_name, chunk_index)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库切片';

CREATE TABLE IF NOT EXISTS ai_usage_log (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id           INT         DEFAULT NULL,
    scene             VARCHAR(32) DEFAULT NULL COMMENT 'assistant / summary / rag',
    model             VARCHAR(64) DEFAULT NULL,
    prompt_tokens     INT         DEFAULT 0,
    completion_tokens INT         DEFAULT 0,
    latency_ms        INT         DEFAULT 0,
    success           TINYINT(1)  DEFAULT 1,
    error_msg         VARCHAR(255) DEFAULT NULL,
    create_time       DATETIME    DEFAULT CURRENT_TIMESTAMP,
    KEY idx_scene_time (scene, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='AI 调用用量审计';
