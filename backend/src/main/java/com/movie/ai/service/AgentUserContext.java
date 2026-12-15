package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Favorite;
import com.movie.entity.Movie;
import com.movie.entity.WatchHistory;
import com.movie.mapper.FavoriteMapper;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.WatchHistoryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 购票助手的用户上下文：把观影记录压成一段很短的画像，注入 system prompt。
 *
 * <p>只做「读 + 压缩」，不调用模型；一次请求最多 3 条 SQL，
 * 输出控制在 120 字以内，避免把 4000 条行为全部塞进上下文。</p>
 */
@Service
@RequiredArgsConstructor
public class AgentUserContext {

    private final WatchHistoryMapper watchHistoryMapper;
    private final FavoriteMapper favoriteMapper;
    private final MovieMapper movieMapper;

    /** 画像 60 秒内复用：同一轮追问不必反复查 3 条 SQL，写操作最多滞后 1 分钟 */
    private static final long TTL_MS = 60_000L;
    private static final int MAX_USERS = 1000;

    private final Map<Integer, CachedProfile> cache = new ConcurrentHashMap<>();

    private record CachedProfile(String text, long at) {
    }

    public String profile(Integer userId) {
        if (userId == null || userId <= 0) {
            return "访客（未登录）：没有观影记录和订单，不要声称知道用户买过什么；推荐时走热门榜。";
        }
        long now = System.currentTimeMillis();
        CachedProfile cached = cache.get(userId);
        if (cached != null && now - cached.at() < TTL_MS) {
            return cached.text();
        }
        String text = build(userId);
        if (cache.size() >= MAX_USERS) {
            cache.clear();
        }
        cache.put(userId, new CachedProfile(text, now));
        return text;
    }

    private String build(Integer userId) {
        List<WatchHistory> recent = watchHistoryMapper.selectList(Wrappers.<WatchHistory>lambdaQuery()
                .eq(WatchHistory::getUserId, userId)
                .orderByDesc(WatchHistory::getWatchedAt)
                .last("limit 30"));

        long favoriteCount = favoriteMapper.selectCount(Wrappers.<Favorite>lambdaQuery()
                .eq(Favorite::getUserId, userId));

        if (recent.isEmpty()) {
            return "已登录用户，但暂无观影记录；推荐走热门榜，不要编造偏好。收藏 " + favoriteCount + " 部。";
        }

        Set<Integer> movieIds = recent.stream()
                .map(WatchHistory::getMovieId)
                .collect(Collectors.toSet());
        Map<Integer, Movie> movies = movieMapper.selectBatchIds(movieIds).stream()
                .collect(Collectors.toMap(Movie::getId, m -> m, (a, b) -> a));

        Map<String, Integer> genreCount = new HashMap<>();
        for (WatchHistory history : recent) {
            Movie movie = movies.get(history.getMovieId());
            if (movie == null || movie.getGenre() == null) {
                continue;
            }
            // 只看 4 星及以上，避免把"看过但不喜欢"算进口味
            if (history.getRating() != null && history.getRating() < 4) {
                continue;
            }
            for (String genre : movie.getGenre().split(",")) {
                if (!genre.isBlank()) {
                    genreCount.merge(genre.trim(), 1, Integer::sum);
                }
            }
        }
        String topGenres = genreCount.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> e.getKey() + e.getValue())
                .collect(Collectors.joining("、"));

        List<String> recentTitles = new ArrayList<>();
        for (WatchHistory history : recent) {
            if (recentTitles.size() >= 3) {
                break;
            }
            Movie movie = movies.get(history.getMovieId());
            if (movie != null) {
                String rating = history.getRating() == null ? "" : history.getRating() + "星";
                recentTitles.add("《" + movie.getTitle() + "》" + rating);
            }
        }

        Map<String, Object> parts = new LinkedHashMap<>();
        parts.put("常看类型", topGenres.isBlank() ? "暂无" : topGenres);
        parts.put("最近看过", String.join("、", recentTitles));
        parts.put("收藏", favoriteCount + " 部");
        return "已登录用户：" + parts.entrySet().stream()
                .map(e -> e.getKey() + " " + e.getValue())
                .collect(Collectors.joining("；"));
    }
}
