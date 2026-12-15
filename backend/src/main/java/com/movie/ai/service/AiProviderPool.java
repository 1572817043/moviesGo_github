package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.ai.entity.AiProviderConfig;
import com.movie.ai.entity.AiUsageLog;
import com.movie.ai.mapper.AiProviderConfigMapper;
import com.movie.ai.mapper.AiUsageLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多厂商模型池：按优先级选厂商，单厂商失败后熔断冷却，自动切下一家。
 *
 * <p>熔断状态放在内存里，重启后清零；数据库只存配置。这样演示时把主厂商地址改错，
 * 下一次请求会立刻切备用，而不会每次都先等 30 秒超时。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProviderPool {

    private static final long BASE_COOLDOWN_MS = 30_000L;
    private static final long MAX_COOLDOWN_MS = 600_000L;

    private final AiProviderConfigMapper configMapper;
    private final AiUsageLogMapper usageLogMapper;
    private final Map<Integer, Breaker> breakers = new ConcurrentHashMap<>();

    public List<AiProviderConfig> enabledConfigs() {
        List<AiProviderConfig> configs = configMapper.selectList(
                Wrappers.<AiProviderConfig>lambdaQuery()
                        .eq(AiProviderConfig::getEnabled, 1));
        configs.sort(Comparator.comparingInt(AiProviderPool::priorityOf)
                .thenComparingInt(c -> c.getId() == null ? 0 : c.getId()));
        return configs;
    }

    /** 可供本次请求尝试的厂商：按优先级排序，跳过冷却中的；工具场景过滤不支持 tools 的 */
    public List<AiProviderConfig> candidates(boolean needTools) {
        long now = System.currentTimeMillis();
        List<AiProviderConfig> result = new ArrayList<>();
        for (AiProviderConfig config : enabledConfigs()) {
            if (needTools && !supportsTools(config)) {
                continue;
            }
            Breaker breaker = breakers.get(config.getId());
            if (breaker == null || breaker.openUntil <= now) {
                result.add(config);
            }
        }
        return result;
    }

    public AiProviderConfig primary() {
        List<AiProviderConfig> configs = enabledConfigs();
        return configs.isEmpty() ? null : configs.get(0);
    }

    public boolean supportsTools(AiProviderConfig config) {
        return config.getSupportsTools() == null || config.getSupportsTools() == 1;
    }

    public void success(AiProviderConfig config) {
        if (config == null || config.getId() == null) {
            return;
        }
        Breaker breaker = breakers.computeIfAbsent(config.getId(), key -> new Breaker());
        synchronized (breaker) {
            breaker.failures = 0;
            breaker.openUntil = 0;
            breaker.lastError = null;
            breaker.lastSuccess = LocalDateTime.now();
        }
    }

    public void failure(AiProviderConfig config, Throwable error) {
        if (config == null || config.getId() == null) {
            return;
        }
        Breaker breaker = breakers.computeIfAbsent(config.getId(), key -> new Breaker());
        String message = brief(error == null ? "未知错误" : error.getMessage());
        synchronized (breaker) {
            breaker.failures++;
            breaker.lastError = message;
            long cooldown = authFailure(message) ? MAX_COOLDOWN_MS
                    : Math.min(MAX_COOLDOWN_MS, BASE_COOLDOWN_MS << Math.min(4, breaker.failures - 1));
            breaker.openUntil = System.currentTimeMillis() + cooldown;
        }
        log.warn("[模型池] {} 失败，冷却 {}s：{}", config.getName(),
                Math.max(1, (breaker.openUntil - System.currentTimeMillis()) / 1000), message);
    }

    /** 管理端总览：当前实际使用哪家、各家状态、今日兜底次数 */
    public Map<String, Object> overview() {
        List<Map<String, Object>> providers = new ArrayList<>();
        Map<String, Object> active = null;
        for (AiProviderConfig config : enabledConfigs()) {
            Map<String, Object> row = statusOf(config);
            providers.add(row);
            if (active == null && "UP".equals(row.get("state"))) {
                active = row;
            }
        }
        AiProviderConfig first = primary();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("active", active);
        data.put("primaryId", first == null ? null : first.getId());
        data.put("primaryName", first == null ? null : first.getName());
        data.put("fallbackActive", active != null && first != null
                && !String.valueOf(active.get("id")).equals(String.valueOf(first.getId())));
        data.put("providers", providers);
        data.put("fallbackToday", countFallbackToday());
        data.put("todayCalls", countTodayCalls());
        return data;
    }

    private Map<String, Object> statusOf(AiProviderConfig config) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", config.getId());
        row.put("name", config.getName());
        row.put("chatModel", config.getChatModel());
        row.put("priority", priorityOf(config));
        row.put("supportsTools", supportsTools(config) ? 1 : 0);
        row.put("enabled", config.getEnabled());
        row.put("isDefault", config.getIsDefault());
        Breaker breaker = breakers.get(config.getId());
        long now = System.currentTimeMillis();
        if (config.getEnabled() == null || config.getEnabled() != 1) {
            row.put("state", "DISABLED");
            row.put("cooldownSeconds", 0);
        } else if (breaker != null && breaker.openUntil > now) {
            row.put("state", "COOLING");
            row.put("cooldownSeconds", Math.max(1, (breaker.openUntil - now + 999) / 1000));
        } else {
            row.put("state", "UP");
            row.put("cooldownSeconds", 0);
        }
        row.put("failures", breaker == null ? 0 : breaker.failures);
        row.put("lastError", breaker == null ? null : breaker.lastError);
        row.put("lastSuccess", breaker == null || breaker.lastSuccess == null
                ? null : breaker.lastSuccess.toString().replace('T', ' ').substring(0, 19));
        return row;
    }

    private long countFallbackToday() {
        return usageLogMapper.selectCount(Wrappers.<AiUsageLog>lambdaQuery()
                .eq(AiUsageLog::getFallback, 1)
                .ge(AiUsageLog::getCreateTime, LocalDate.now().atStartOfDay()));
    }

    private long countTodayCalls() {
        return usageLogMapper.selectCount(Wrappers.<AiUsageLog>lambdaQuery()
                .ge(AiUsageLog::getCreateTime, LocalDate.now().atStartOfDay()));
    }

    private static int priorityOf(AiProviderConfig config) {
        return config.getPriority() == null ? 100 : config.getPriority();
    }

    private static boolean authFailure(String message) {
        return message.contains("401") || message.contains("403")
                || message.contains("密钥") || message.contains("权限");
    }

    private static String brief(String message) {
        if (message == null) {
            return "未知错误";
        }
        String cleaned = message.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 120 ? cleaned.substring(0, 120) + "..." : cleaned;
    }

    private static class Breaker {
        private int failures;
        private long openUntil;
        private String lastError;
        private LocalDateTime lastSuccess;
    }
}
