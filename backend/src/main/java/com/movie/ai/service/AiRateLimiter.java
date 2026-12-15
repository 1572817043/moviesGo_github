package com.movie.ai.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 接口的轻量限流：滑动窗口计数，单机内存实现。
 *
 * <p>模型调用既慢又花钱，公开接口被刷会直接打满额度，所以按「登录用户 / 访客 IP」
 * 限制调用频率。多实例部署时应换成 Redis 计数，这里是课程设计规模下的取舍。</p>
 */
@Slf4j
@Component
public class AiRateLimiter {

    private static final int MAX_KEYS = 5000;

    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    /**
     * 尝试获取一次调用额度。
     *
     * @return 0 表示放行；大于 0 表示被限流，值为还需等待的秒数
     */
    public long tryAcquire(String key, int limit, long windowMillis) {
        if (key == null) {
            key = "anonymous";
        }
        long now = System.currentTimeMillis();
        Deque<Long> stamps = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (stamps) {
            while (!stamps.isEmpty() && now - stamps.peekFirst() >= windowMillis) {
                stamps.pollFirst();
            }
            if (stamps.size() >= limit) {
                long oldest = stamps.peekFirst() == null ? now : stamps.peekFirst();
                long waitMs = windowMillis - (now - oldest);
                return Math.max(1, (waitMs + 999) / 1000);
            }
            stamps.addLast(now);
        }
        return 0;
    }

    /** 定期丢弃空窗口，防止 key 无限增长 */
    public void sweep(long windowMillis) {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Deque<Long>>> it = windows.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Long> q = it.next().getValue();
            synchronized (q) {
                while (!q.isEmpty() && now - q.peekFirst() >= windowMillis) {
                    q.pollFirst();
                }
                if (q.isEmpty()) {
                    it.remove();
                }
            }
        }
        if (windows.size() > MAX_KEYS) {
            log.warn("限流窗口数量异常：{}", windows.size());
        }
    }

    /** 每 10 分钟清一次过期窗口 */
    @Scheduled(fixedDelay = 600_000L)
    public void sweepScheduled() {
        sweep(600_000L);
    }

    public int size() {
        return windows.size();
    }
}
