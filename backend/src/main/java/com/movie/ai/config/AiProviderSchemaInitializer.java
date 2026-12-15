package com.movie.ai.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * AI 配置表的轻量迁移：老库启动时自动补优先级、工具能力、兜底日志字段。
 * 每步单独 try/catch，字段已存在时静默跳过，不影响启动。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class AiProviderSchemaInitializer implements CommandLineRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        boolean addedPriority = addColumn("ai_provider_config",
                "ALTER TABLE ai_provider_config ADD COLUMN priority INT NOT NULL DEFAULT 100");
        addColumn("ai_provider_config",
                "ALTER TABLE ai_provider_config ADD COLUMN supports_tools TINYINT NOT NULL DEFAULT 1");
        addColumn("ai_usage_log",
                "ALTER TABLE ai_usage_log ADD COLUMN provider_id INT NULL");
        addColumn("ai_usage_log",
                "ALTER TABLE ai_usage_log ADD COLUMN provider_name VARCHAR(64) NULL");
        addColumn("ai_usage_log",
                "ALTER TABLE ai_usage_log ADD COLUMN fallback TINYINT DEFAULT 0");

        if (addedPriority) {
            try {
                int rows = jdbcTemplate.update(
                        "UPDATE ai_provider_config SET priority = 10 WHERE is_default = 1");
                if (rows > 0) {
                    log.info("[AI配置] 已把默认厂商优先级设为 10");
                }
            } catch (Exception e) {
                log.debug("[AI配置] 默认优先级初始化跳过：{}", e.getMessage());
            }
        }
    }

    private boolean addColumn(String table, String sql) {
        try {
            jdbcTemplate.execute(sql);
            log.info("[AI配置] 表 {} 字段已补充", table);
            return true;
        } catch (Exception e) {
            log.debug("[AI配置] 字段已存在或无法添加（{}）：{}", table, e.getMessage());
            return false;
        }
    }
}
