package com.movie.ai.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 只读工具的短时缓存：同一部片的口碑、同一条规则在几十秒内被反复问时不再查库。
 * 只缓存不带个性化参数、不写会话记忆的工具，避免串用户或漏记实体。
 */
@Component
public class AgentToolCache {

    private static final int MAX_ENTRIES = 500;
    private static final long REVIEW_TTL = 120_000L;
    private static final long POLICY_TTL = 300_000L;

    private record Entry(String value, long expireAt) {
    }

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    /** 只缓存纯查询：口碑 2 分钟、规则 5 分钟；带会话记忆或个性化参数的工具不缓存 */
    public static long ttl(String tool) {
        return switch (tool) {
            case "get_movie_reviews" -> REVIEW_TTL;
            case "search_policy" -> POLICY_TTL;
            default -> 0L;
        };
    }

    public String get(String key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.expireAt() < System.currentTimeMillis()) {
            store.remove(key);
            return null;
        }
        return entry.value();
    }

    public void put(String key, String value, long ttlMillis) {
        if (store.size() > MAX_ENTRIES) {
            store.clear();
        }
        store.put(key, new Entry(value, System.currentTimeMillis() + ttlMillis));
    }
}
