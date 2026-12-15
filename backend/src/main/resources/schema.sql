CREATE TABLE IF NOT EXISTS SPRING_SESSION (
    PRIMARY_ID CHAR(36) NOT NULL,
    SESSION_ID CHAR(36) NOT NULL,
    CREATION_TIME BIGINT NOT NULL,
    LAST_ACCESS_TIME BIGINT NOT NULL,
    MAX_INACTIVE_INTERVAL INT NOT NULL,
    EXPIRY_TIME BIGINT NOT NULL,
    PRINCIPAL_NAME VARCHAR(100),
    PRIMARY KEY (PRIMARY_ID),
    UNIQUE INDEX SPRING_SESSION_IX1 (SESSION_ID),
    INDEX SPRING_SESSION_IX2 (EXPIRY_TIME),
    INDEX SPRING_SESSION_IX3 (PRINCIPAL_NAME)
);

CREATE TABLE IF NOT EXISTS SPRING_SESSION_ATTRIBUTES (
    SESSION_PRIMARY_ID CHAR(36) NOT NULL,
    ATTRIBUTE_NAME VARCHAR(200) NOT NULL,
    ATTRIBUTE_BYTES BLOB NOT NULL,
    PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT SPRING_SESSION_ATTRIBUTES_FK
        FOREIGN KEY (SESSION_PRIMARY_ID)
        REFERENCES SPRING_SESSION(PRIMARY_ID)
        ON DELETE CASCADE
);

-- V1: 操作日志表
CREATE TABLE IF NOT EXISTS operation_logs (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50),
    method VARCHAR(10),
    uri VARCHAR(255),
    operation_type VARCHAR(20),
    ip VARCHAR(50),
    args_count INT,
    elapsed_ms BIGINT,
    status VARCHAR(10),
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- V2: 影评表
CREATE TABLE IF NOT EXISTS reviews (
    id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL,
    movie_id INT NOT NULL,
    rating INT NOT NULL CHECK (rating >= 1 AND rating <= 5),
    content TEXT,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- V5: 规范化类型
CREATE TABLE IF NOT EXISTS genres (
    id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE
);
CREATE TABLE IF NOT EXISTS movie_genre (
    id INT AUTO_INCREMENT PRIMARY KEY,
    movie_id INT NOT NULL,
    genre_id INT NOT NULL
);
INSERT IGNORE INTO genres (name) VALUES
('动作'), ('喜剧'), ('剧情'), ('科幻'), ('爱情'),
('悬疑'), ('恐怖'), ('动画'), ('奇幻'), ('犯罪'),
('战争'), ('历史'), ('武侠'), ('纪录片'), ('音乐');

-- V6: 影厅布局
CREATE TABLE IF NOT EXISTS hall_layouts (
    id INT AUTO_INCREMENT PRIMARY KEY,
    hall_number VARCHAR(20) NOT NULL UNIQUE,
    rows_num INT NOT NULL DEFAULT 8,
    cols_num INT NOT NULL DEFAULT 12,
    layout_json TEXT COMMENT 'JSON: {aisles:[], exits:[], blocked:[]}'
);
INSERT IGNORE INTO hall_layouts (hall_number, rows_num, cols_num) VALUES
('1号厅', 8, 12), ('2号厅', 8, 12), ('3号厅', 8, 12),
('4号厅', 6, 10), ('5号厅', 6, 10),
('IMAX厅', 12, 18), ('VIP厅', 5, 8);-- V7: 影迷圈
CREATE TABLE IF NOT EXISTS forum_post (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL,
    author_name VARCHAR(40) NULL COMMENT '导入内容的作者昵称；为空时取 users.name',
    movie_id INT NULL,
    title VARCHAR(80) NOT NULL,
    content TEXT NOT NULL,
    images TEXT COMMENT 'JSON 数组，元素为 forum/xxx.jpg',
    like_count INT NOT NULL DEFAULT 0,
    favorite_count INT NOT NULL DEFAULT 0,
    comment_count INT NOT NULL DEFAULT 0,
    status TINYINT NOT NULL DEFAULT 1,
    source VARCHAR(16) NOT NULL DEFAULT 'local' COMMENT 'local / douban',
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    INDEX idx_forum_post_time (create_time),
    INDEX idx_forum_post_user (user_id),
    INDEX idx_forum_post_movie (movie_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS forum_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id INT NOT NULL,
    author_name VARCHAR(40) NULL COMMENT '导入内容的作者昵称；为空时取 users.name',
    parent_id BIGINT NULL COMMENT '根评论 id；为空表示主评论',
    reply_to_user_id INT NULL,
    reply_to_comment_id BIGINT NULL,
    content VARCHAR(500) NOT NULL,
    like_count INT NOT NULL DEFAULT 0,
    status TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME NOT NULL,
    INDEX idx_forum_comment_post (post_id, parent_id, id),
    INDEX idx_forum_comment_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS forum_post_like (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id INT NOT NULL,
    create_time DATETIME NOT NULL,
    UNIQUE KEY uk_forum_post_like (post_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS forum_comment_like (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    comment_id BIGINT NOT NULL,
    user_id INT NOT NULL,
    create_time DATETIME NOT NULL,
    UNIQUE KEY uk_forum_comment_like (comment_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS forum_post_favorite (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id INT NOT NULL,
    create_time DATETIME NOT NULL,
    UNIQUE KEY uk_forum_post_fav (post_id, user_id),
    KEY idx_forum_fav_user (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
