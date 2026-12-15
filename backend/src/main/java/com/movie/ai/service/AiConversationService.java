package com.movie.ai.service;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 会话索引：ai_conversation 只存标题与时间，消息正文仍在 ai_chat_message。
 *
 * <p>这样做的好处：会话列表不依赖 GROUP BY 全表扫描，标题可直接改名，
 * 空会话（刚点“新建”还没提问）也能稳定出现在列表里。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiConversationService {

    private static final int TITLE_MAX = 40;
    private static final int PREVIEW_MAX = 60;

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void init() {
        try {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS ai_conversation (
                      id BIGINT AUTO_INCREMENT PRIMARY KEY,
                      session_id VARCHAR(64) NOT NULL,
                      user_id INT NOT NULL,
                      title VARCHAR(64) NOT NULL DEFAULT '新对话',
                      created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                      updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                      UNIQUE KEY uk_ai_conv_session (session_id),
                      KEY idx_ai_conv_user (user_id, updated_at)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            Integer idx = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.statistics
                    WHERE table_schema = DATABASE() AND table_name = 'ai_chat_message'
                      AND index_name = 'idx_ai_msg_user'
                    """, Integer.class);
            if (idx != null && idx == 0) {
                jdbcTemplate.execute("CREATE INDEX idx_ai_msg_user ON ai_chat_message(user_id, id)");
            }
        } catch (Exception e) {
            log.warn("[AI会话] 初始化表/索引失败：{}", e.getMessage());
        }
    }

    /** 首次提问时写标题；已有会话只更新时间 */
    public void touch(String sessionId, Integer userId, String firstQuestion) {
        if (sessionId == null || userId == null) {
            return;
        }
        try {
            jdbcTemplate.update("""
                    INSERT INTO ai_conversation (session_id, user_id, title, created_at, updated_at)
                    VALUES (?, ?, ?, NOW(), NOW())
                    ON DUPLICATE KEY UPDATE updated_at = NOW(),
                    title = IF(title = '新对话', VALUES(title), title)
                    """, sessionId, userId, title(firstQuestion));
        } catch (Exception e) {
            log.warn("[AI会话] 更新会话索引失败：{}", e.getMessage());
        }
    }

    /** 兼容早期只写消息、没写索引的会话 */
    public void backfill(Integer userId) {
        if (userId == null) {
            return;
        }
        try {
            jdbcTemplate.update("""
                    INSERT IGNORE INTO ai_conversation (session_id, user_id, title, created_at, updated_at)
                    SELECT t.session_id, t.user_id, LEFT(t.content, 40), t.create_time,
                           (SELECT MAX(x.create_time) FROM ai_chat_message x WHERE x.session_id = t.session_id)
                    FROM ai_chat_message t
                    JOIN (SELECT session_id, MIN(id) AS mid FROM ai_chat_message
                          WHERE user_id = ? AND role = 'user' GROUP BY session_id) g ON g.mid = t.id
                    """, userId);
        } catch (Exception e) {
            log.warn("[AI会话] 回填会话索引失败：{}", e.getMessage());
        }
    }

    public List<Map<String, Object>> list(Integer userId, String keyword) {
        // 建了但一句话没说的会话直接清掉
        jdbcTemplate.update("""
                DELETE c FROM ai_conversation c
                WHERE c.user_id = ?
                  AND NOT EXISTS (SELECT 1 FROM ai_chat_message m WHERE m.session_id = c.session_id)
                """, userId);
        backfill(userId);
        String kw = keyword == null || keyword.isBlank() ? null : keyword.trim();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT c.session_id, c.title, c.updated_at,
                       (SELECT COUNT(*) FROM ai_chat_message m
                        WHERE m.session_id = c.session_id AND m.role IN ('user', 'assistant')) AS msg_count,
                       (SELECT m.content FROM ai_chat_message m
                        WHERE m.session_id = c.session_id AND m.role IN ('user', 'assistant')
                        ORDER BY m.id DESC LIMIT 1) AS preview
                FROM ai_conversation c
                WHERE c.user_id = ?
                  AND (? IS NULL
                       OR c.title LIKE CONCAT('%', ?, '%')
                       OR EXISTS (SELECT 1 FROM ai_chat_message m2
                                  WHERE m2.session_id = c.session_id AND m2.content LIKE CONCAT('%', ?, '%')))
                ORDER BY c.updated_at DESC
                LIMIT 50
                """, userId, kw, kw, kw);
        for (Map<String, Object> row : rows) {
            row.put("sessionId", String.valueOf(row.get("session_id")));
            row.put("preview", clip(String.valueOf(row.get("preview")), PREVIEW_MAX));
        }
        return rows;
    }

    public boolean owns(String sessionId, Integer userId) {
        if (sessionId == null || userId == null) {
            return false;
        }
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_conversation WHERE session_id = ? AND user_id = ?",
                Integer.class, sessionId, userId);
        return n != null && n > 0;
    }

    public int rename(String sessionId, Integer userId, String title) {
        String cleaned = title(title);
        return jdbcTemplate.update(
                "UPDATE ai_conversation SET title = ? WHERE session_id = ? AND user_id = ?",
                cleaned, sessionId, userId);
    }

    public int delete(String sessionId, Integer userId) {
        Integer owned = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_conversation WHERE session_id = ? AND user_id = ?",
                Integer.class, sessionId, userId);
        if (owned == null || owned == 0) {
            return 0;
        }
        jdbcTemplate.update("DELETE FROM ai_chat_message WHERE session_id = ?", sessionId);
        return jdbcTemplate.update("DELETE FROM ai_conversation WHERE session_id = ? AND user_id = ?",
                sessionId, userId);
    }

    private String title(String text) {
        if (text == null || text.isBlank()) {
            return "新对话";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() > TITLE_MAX ? clean.substring(0, TITLE_MAX) : clean;
    }

    private String clip(String text, int max) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() > max ? clean.substring(0, max) + "…" : clean;
    }
}
