package com.movie.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.movie.dto.RecommendItem;
import com.movie.entity.Favorite;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.WatchHistory;
import com.movie.mapper.FavoriteMapper;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.WatchHistoryMapper;
import com.movie.util.MovieRunStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 个性化推荐服务：负责数据装配、候选过滤与缓存，打分为纯本地计算。
 *
 * <p><b>首页请求不会调用任何大模型。</b>一次推荐 = 读一次内存中的行为矩阵 +
 * 对 200 余部候选做一次线性打分，实测 10ms 以内；结果缓存 3 分钟，
 * 用户标记看过/评分/收藏时才失效。</p>
 */
@Service
@RequiredArgsConstructor
public class RecommendService {

    private final WatchHistoryMapper watchHistoryMapper;
    private final FavoriteMapper favoriteMapper;
    private final OrderMapper orderMapper;
    private final MovieMapper movieMapper;
    private final RecommendScorer scorer;

    private static final long CACHE_TTL_MS = 3 * 60 * 1000L;
    private static final long CONTEXT_TTL_MS = 60 * 1000L;
    /** 时间衰减系数：半衰期约 125 天（exp(-125/180) ≈ 0.5） */
    private static final double DECAY_DAYS = 180.0;

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private volatile RecommendScorer.Context contextCache;
    private volatile long contextAt;

    private record CacheEntry(long at, List<RecommendItem> items) {
    }

    /** 数据变更后清空缓存（标记看过、改评分、收藏时调用） */
    public void invalidate() {
        cache.clear();
        contextCache = null;
    }

    public List<RecommendItem> recommend(int userId, int limit) {
        return recommend(userId, limit, true, List.of());
    }

    public List<RecommendItem> recommend(int userId, int limit, boolean personalized) {
        return recommend(userId, limit, personalized, List.of());
    }

    /**
     * @param personalized     false 时走热门榜，不使用任何个人历史（算法推荐管理规定要求的关闭开关）
     * @param preferredGenres  冷启动引导：用户主动选择的类型
     */
    public List<RecommendItem> recommend(int userId, int limit, boolean personalized,
                                         List<String> preferredGenres) {
        String cacheKey = userId + "|" + personalized + "|"
                + (preferredGenres == null ? "" : String.join(",", preferredGenres));
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() - cached.at < CACHE_TTL_MS
                && cached.items.size() >= limit) {
            return cached.items.subList(0, limit);
        }

        RecommendScorer.Context ctx = context();
        List<Movie> candidates = productionCandidates(ctx);
        int size = Math.min(30, Math.max(limit, 12));
        List<RecommendItem> items = personalized
                ? scorer.rank(ctx, candidates, userId, preferredGenres, size,
                        RecommendScorer.Mode.HYBRID, true, true)
                : scorer.rank(ctx, candidates, userId, List.of(), size,
                        RecommendScorer.Mode.POPULAR, false, false);

        cache.put(cacheKey, new CacheEntry(System.currentTimeMillis(), items));
        return items.size() > limit ? items.subList(0, limit) : items;
    }

    /**
     * 离线评估用：可指定留出影片与算法模式，不受档期过滤影响。
     * 仅供管理端脚本调用，不在首页请求路径上。
     */
    public List<RecommendItem> evalRank(int userId, int holdoutMovieId, int limit,
                                        RecommendScorer.Mode mode) {
        // 严格留一：重建上下文时同时剔除该用户的留出行为，相似度矩阵也不含这条记录
        RecommendScorer.Context evalCtx = buildContext(userId, holdoutMovieId);
        List<Movie> all = new ArrayList<>(evalCtx.catalog());
        return scorer.rank(evalCtx, all, userId, List.of(), limit, mode, true, false);
    }

    /** 生产候选：优先在映；在映不足 8 部时补待映，避免推荐位全是看不了的片 */
    private List<Movie> productionCandidates(RecommendScorer.Context ctx) {
        LocalDate today = LocalDate.now();
        List<Movie> bookable = ctx.catalog().stream()
                .filter(m -> MovieRunStatus.bookable(m, today))
                .toList();
        if (bookable.size() >= 8) {
            return bookable;
        }
        List<Movie> withUpcoming = ctx.catalog().stream()
                .filter(m -> MovieRunStatus.bookable(m, today)
                        || MovieRunStatus.UPCOMING.equals(MovieRunStatus.of(m, today)))
                .toList();
        return withUpcoming.isEmpty() ? ctx.catalog() : withUpcoming;
    }

    /** 构建（并缓存）行为矩阵、相似度与热度；60 秒内复用，写操作立即失效 */
    private RecommendScorer.Context context() {
        RecommendScorer.Context cached = contextCache;
        if (cached != null && System.currentTimeMillis() - contextAt < CONTEXT_TTL_MS) {
            return cached;
        }
        synchronized (this) {
            if (contextCache != null && System.currentTimeMillis() - contextAt < CONTEXT_TTL_MS) {
                return contextCache;
            }
            RecommendScorer.Context built = buildContext(-1, -1);
            contextCache = built;
            contextAt = System.currentTimeMillis();
            return built;
        }
    }

    private RecommendScorer.Context buildContext(int excludeUserId, int excludeMovieId) {
        List<Movie> catalog = movieMapper.selectList(null);
        Map<Integer, Movie> movieMap = new LinkedHashMap<>();
        Map<Integer, Set<String>> genresOf = new HashMap<>();
        for (Movie movie : catalog) {
            movieMap.put(movie.getId(), movie);
            Set<String> genres = new HashSet<>();
            if (movie.getGenre() != null) {
                for (String genre : movie.getGenre().split(",")) {
                    if (!genre.isBlank()) {
                        genres.add(genre.trim());
                    }
                }
            }
            genresOf.put(movie.getId(), genres);
        }

        LocalDateTime now = LocalDateTime.now();

        Map<Integer, Map<Integer, Integer>> ratings = new HashMap<>();
        Map<Integer, Map<Integer, Double>> signed = new HashMap<>();
        Map<Integer, Map<Integer, Double>> positive = new HashMap<>();
        Map<Integer, Set<Integer>> movieUsers = new HashMap<>();
        Map<Integer, Double> popRaw = new HashMap<>();

        for (Signal signal : collectSignals()) {
            if (signal.userId() == excludeUserId && signal.movieId() == excludeMovieId) {
                continue;
            }
            LocalDateTime at = signal.at() == null ? now : signal.at();
            double decay = decay(at, now);
            double signedWeight = (signal.rating() - 3.0) * decay;

            ratings.computeIfAbsent(signal.userId(), k -> new HashMap<>())
                    .putIfAbsent(signal.movieId(), signal.rating());
            signed.computeIfAbsent(signal.userId(), k -> new HashMap<>())
                    .merge(signal.movieId(), signedWeight, Double::sum);
            if (signedWeight > 0) {
                positive.computeIfAbsent(signal.userId(), k -> new HashMap<>())
                        .merge(signal.movieId(), signedWeight, Double::sum);
            }
            movieUsers.computeIfAbsent(signal.movieId(), k -> new HashSet<>()).add(signal.userId());
            // 热度只统计近一年，且越近权重越高，避免老爆款永远霸榜
            popRaw.merge(signal.movieId(), decay * signal.popWeight(), Double::sum);
        }

        Map<Long, Double> itemSim = buildItemSimilarity(positive);
        Map<Integer, Map<Integer, Double>> userSim = buildUserSimilarity(positive, movieUsers);
        Map<Integer, Double> popularity = normalizePopularity(popRaw);

        return new RecommendScorer.Context(catalog, movieMap, genresOf, ratings, signed, positive,
                popularity, itemSim, userSim);
    }

    /** 显式行为：看过/评分、收藏、已支付订单；后两者是弱信号，用于补足冷启动与稀疏数据 */
    private record Signal(int userId, int movieId, int rating, LocalDateTime at, double popWeight) {
    }

    private List<Signal> collectSignals() {
        List<Signal> signals = new ArrayList<>();
        for (WatchHistory history : watchHistoryMapper.selectList(new QueryWrapper<>())) {
            signals.add(new Signal(history.getUserId(), history.getMovieId(),
                    history.getRating() == null ? 3 : history.getRating(), history.getWatchedAt(), 1.0));
        }
        for (Favorite favorite : favoriteMapper.selectList(new QueryWrapper<>())) {
            signals.add(new Signal(favorite.getUserId(), favorite.getMovieId(), 4,
                    favorite.getCreateTime(), 0.8));
        }
        QueryWrapper<Order> paid = new QueryWrapper<>();
        paid.in("status", List.of("paid", "ticketed", "completed"));
        for (Order order : orderMapper.selectList(paid)) {
            LocalDateTime at = order.getPayTime() != null ? order.getPayTime() : order.getCreateTime();
            signals.add(new Signal(order.getUserId(), order.getMovieId(), 5, at, 1.5));
        }
        return signals;
    }

    /** 物品-物品余弦：在「评分权重 × 时间衰减」向量上计算 */
    private Map<Long, Double> buildItemSimilarity(Map<Integer, Map<Integer, Double>> positive) {
        Map<Long, Double> dot = new HashMap<>();
        Map<Integer, Double> norm = new HashMap<>();
        for (Map<Integer, Double> weights : positive.values()) {
            List<Map.Entry<Integer, Double>> entries = new ArrayList<>(weights.entrySet());
            for (Map.Entry<Integer, Double> entry : entries) {
                norm.merge(entry.getKey(), entry.getValue() * entry.getValue(), Double::sum);
            }
            for (int i = 0; i < entries.size(); i++) {
                for (int j = i + 1; j < entries.size(); j++) {
                    int a = entries.get(i).getKey();
                    int b = entries.get(j).getKey();
                    double value = entries.get(i).getValue() * entries.get(j).getValue();
                    dot.merge(pairKey(a, b), value, Double::sum);
                }
            }
        }
        Map<Long, Double> sim = new HashMap<>();
        for (Map.Entry<Long, Double> entry : dot.entrySet()) {
            int a = (int) (entry.getKey() / 100000);
            int b = (int) (entry.getKey() % 100000);
            double na = norm.getOrDefault(a, 0.0);
            double nb = norm.getOrDefault(b, 0.0);
            if (na > 0 && nb > 0) {
                sim.put(entry.getKey(), entry.getValue() / Math.sqrt(na * nb));
            }
        }
        return sim;
    }

    /** 用户-用户余弦：用共同评分的影片做向量 */
    private Map<Integer, Map<Integer, Double>> buildUserSimilarity(
            Map<Integer, Map<Integer, Double>> positive, Map<Integer, Set<Integer>> movieUsers) {
        Map<Integer, Double> norm = new HashMap<>();
        for (Map.Entry<Integer, Map<Integer, Double>> entry : positive.entrySet()) {
            double sum = 0;
            for (double weight : entry.getValue().values()) {
                sum += weight * weight;
            }
            norm.put(entry.getKey(), Math.sqrt(sum));
        }

        // 按影片倒排累加点积：同一部片的两个观众贡献 w(u,i)*w(v,i)
        Map<Long, Double> dot = new HashMap<>();
        for (Map.Entry<Integer, Set<Integer>> entry : movieUsers.entrySet()) {
            int movieId = entry.getKey();
            List<Integer> users = new ArrayList<>(entry.getValue());
            for (int i = 0; i < users.size(); i++) {
                for (int j = i + 1; j < users.size(); j++) {
                    int u = users.get(i);
                    int v = users.get(j);
                    double wu = positive.getOrDefault(u, Map.of()).getOrDefault(movieId, 0.0);
                    double wv = positive.getOrDefault(v, Map.of()).getOrDefault(movieId, 0.0);
                    if (wu > 0 && wv > 0) {
                        dot.merge(pairKey(u, v), wu * wv, Double::sum);
                    }
                }
            }
        }

        Map<Integer, Map<Integer, Double>> sim = new HashMap<>();
        for (Map.Entry<Long, Double> entry : dot.entrySet()) {
            int u = (int) (entry.getKey() / 100000);
            int v = (int) (entry.getKey() % 100000);
            double denominator = norm.getOrDefault(u, 0.0) * norm.getOrDefault(v, 0.0);
            if (denominator <= 0) {
                continue;
            }
            double cosine = entry.getValue() / denominator;
            if (cosine > 0.01) {
                sim.computeIfAbsent(u, k -> new HashMap<>()).put(v, cosine);
                sim.computeIfAbsent(v, k -> new HashMap<>()).put(u, cosine);
            }
        }
        return sim;
    }

    private Map<Integer, Double> normalizePopularity(Map<Integer, Double> raw) {
        Map<Integer, Double> result = new HashMap<>();
        double max = raw.values().stream().mapToDouble(Double::doubleValue).max().orElse(1);
        if (max <= 0) {
            return result;
        }
        double logMax = Math.log1p(max);
        for (Map.Entry<Integer, Double> entry : raw.entrySet()) {
            result.put(entry.getKey(), Math.log1p(entry.getValue()) / logMax);
        }
        return result;
    }

    private double decay(LocalDateTime watchedAt, LocalDateTime now) {
        if (watchedAt == null) {
            return 0.6;
        }
        long days = Duration.between(watchedAt, now).toDays();
        if (days <= 0) {
            return 1.0;
        }
        return Math.exp(-days / DECAY_DAYS);
    }

    private static long pairKey(int a, int b) {
        int x = Math.min(a, b);
        int y = Math.max(a, b);
        return (long) x * 100000 + y;
    }

    /** 数据规模，供文档与调试接口展示 */
    public Map<String, Object> stats() {
        RecommendScorer.Context ctx = context();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("movies", ctx.catalog().size());
        result.put("users", ctx.ratings().size());
        result.put("interactions", ctx.ratings().values().stream().mapToInt(Map::size).sum());
        result.put("itemPairs", ctx.itemSim().size());
        return result;
    }
}
