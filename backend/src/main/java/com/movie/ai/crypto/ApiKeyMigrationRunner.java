package com.movie.ai.crypto;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把历史遗留的明文密钥就地加密。
 *
 * <p>启动时扫一遍 ai_provider_config，凡是不带 {@code enc:v1:} 前缀的记录就地改写为密文。
 * 用 JdbcTemplate 直接读写原始值，绕开实体上的 TypeHandler，避免“读出来就解密、写回去又加密”的循环。
 * 幂等：全部带前缀时什么都不做，所以每次重启都能安全执行。
 */
@Slf4j
@Component
@Order(20)
@RequiredArgsConstructor
public class ApiKeyMigrationRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;
    private final SecretCipher cipher;

    @Override
    public void run(ApplicationArguments args) {
        List<Map<String, Object>> rows;
        try {
            rows = jdbcTemplate.queryForList("SELECT id, api_key FROM ai_provider_config");
        } catch (Exception e) {
            log.warn("读取模型配置失败，跳过密钥迁移：{}", e.getMessage());
            return;
        }

        int migrated = 0;
        for (Map<String, Object> row : rows) {
            Object raw = row.get("api_key");
            String plain = raw == null ? null : String.valueOf(raw);
            if (plain == null || plain.isBlank() || SecretCipher.isEncrypted(plain)) {
                continue;
            }
            try {
                jdbcTemplate.update("UPDATE ai_provider_config SET api_key = ? WHERE id = ?",
                        cipher.encrypt(plain), row.get("id"));
                migrated++;
            } catch (Exception e) {
                log.error("配置 #{} 密钥加密失败：{}", row.get("id"), e.getMessage());
            }
        }
        if (migrated > 0) {
            log.info("已将 {} 条明文密钥迁移为密文存储", migrated);
        } else {
            log.info("模型密钥均为密文存储，无需迁移");
        }
    }
}
