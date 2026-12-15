package com.movie.service;

import com.movie.dto.RecommendItem;
import com.movie.entity.Movie;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 推荐打分器：只做「给定数据 → 排序结果」，不查库、不缓存。
 *
 * <p>五路信号：物品协同过滤、用户协同过滤、内容偏好、热度、新鲜度。
 * 具体公式见《推荐算法说明.md》。</p>
 */
@Service
public class RecommendScorer {

    public enum Mode { HYBRID, ITEM_CF, USER_CF, CONTENT, POPULAR }

    /** 混合权重：物品 CF 为主，用户 CF 补稀疏，内容保证可解释，热度与新鲜度做兜底 */
    public static final double W_ITEM_CF = 0.80;
    public static final double W_USER_CF = 0.05;
    public static final double W_CONTENT = 0.08;
    public static final double W_POP = 0.04;
    public static final double W_FRESH = 0.03;

    /** 冷启动权重：没有行为时只能靠热度与内容；用户选了类型则内容为主 */
    private static final double COLD_POP = 0.60;
    private static final double COLD_CONTENT = 0.25;
    private static final double COLD_FRESH = 0.15;
    /** 冷启动用户主动选择类型时，每个类型的偏好加成 */
    private static final double PREFERRED_BOOST = 0.55;

    /** 时间衰减系数（天）：半衰期约 125 天 */
    private static final double DECAY_DAYS = 180.0;
    /** 用户相似邻居数上限 */
    private static final int MAX_NEIGHBORS = 20;

    public record Context(List<Movie> catalog,
                          Map<Integer, Movie> movieMap,
                          Map<Integer, Set<String>> genresOf,
                          Map<Integer, Map<Integer, Integer>> ratings,
                          Map<Integer, Map<Integer, Double>> signedWeights,
                          Map<Integer, Map<Integer, Double>> positiveWeights,
                          Map<Integer, Double> popularity,
                          Map<Long, Double> itemSim,
                          Map<Integer, Map<Integer, Double>> userSim) {
    }

    private record Scored(Movie movie, double raw, double itemCf, double userCf,
                          double content, double pop, double fresh) {
    }

    public List<RecommendItem> rank(Context ctx, List<Movie> candidates, int userId,
                                    List<String> preferredGenres, int limit, Mode mode,
                                    boolean excludeWatched, boolean diversify) {
        LocalDate today = LocalDate.now();
        Map<Integer, Double> mine = ctx.signedWeights().getOrDefault(userId, Map.of());
        Map<Integer, Double> minePositive = ctx.positiveWeights().getOrDefault(userId, Map.of());
        Map<Integer, Integer> myRatings = ctx.ratings().getOrDefault(userId, Map.of());
        boolean coldStart = mine.size() < 3;
        boolean hasPreference = coldStart && preferredGenres != null && !preferredGenres.isEmpty();
        Set<String> preferredSet = hasPreference ? new HashSet<>(preferredGenres) : Set.of();

        Map<String, Double> affinity = buildAffinity(mine, ctx, preferredGenres, coldStart);
        Map<Integer, Double> neighbors = topNeighbors(ctx.userSim().getOrDefault(userId, Map.of()));

        List<Scored> pool = new ArrayList<>();
        for (Movie movie : candidates) {
            if (excludeWatched && myRatings.containsKey(movie.getId())) {
                continue;
            }
            double itemCf = coldStart ? 0 : itemCf(movie.getId(), minePositive, ctx.itemSim());
            double userCf = coldStart ? 0 : userCf(movie.getId(), ctx, neighbors);
            double content = contentScore(movie.getId(), ctx.genresOf(), affinity,
                    hasPreference, preferredSet);
            double pop = ctx.popularity().getOrDefault(movie.getId(), 0.0);
            double fresh = freshness(movie, today);
            double raw = switch (mode) {
                case POPULAR -> pop;
                case CONTENT -> content;
                case ITEM_CF -> itemCf;
                case USER_CF -> userCf;
                case HYBRID -> hybridScore(coldStart, hasPreference, itemCf, userCf, content, pop, fresh);
            };
            pool.add(new Scored(movie, raw, itemCf, userCf, content, pop, fresh));
        }
        if (pool.isEmpty()) {
            return List.of();
        }

        List<Scored> picked = diversify
                ? pickDiverse(pool, limit)
                : pool.stream().sorted(Comparator.comparingDouble(Scored::raw).reversed())
                        .limit(limit).toList();

        return toItems(picked, ctx, userId, myRatings, minePositive, neighbors,
                coldStart, hasPreference, preferredSet, mode);
    }

    private double hybridScore(boolean coldStart, boolean hasPreference,
                               double itemCf, double userCf, double content, double pop, double fresh) {
        if (!coldStart) {
            return W_ITEM_CF * itemCf + W_USER_CF * userCf + W_CONTENT * content
                    + W_POP * pop + W_FRESH * fresh;
        }
        if (hasPreference) {
            return 0.62 * content + 0.30 * pop + 0.08 * fresh;
        }
        return COLD_POP * pop + COLD_CONTENT * content + COLD_FRESH * fresh;
    }

    /**
     * 多样性重排：按原始分从高到低挑，同主类型第 3 部起扣分，
     * 防止 8 条推荐全是「悬疑」或全是同一系列。
     */
    private List<Scored> pickDiverse(List<Scored> pool, int limit) {
        List<Scored> remaining = new ArrayList<>(pool);
        List<Scored> picked = new ArrayList<>();
        Map<String, Integer> genreCount = new HashMap<>();
        while (picked.size() < limit && !remaining.isEmpty()) {
            Scored best = null;
            double bestAdjusted = Double.NEGATIVE_INFINITY;
            for (Scored s : remaining) {
                String primary = primaryGenre(s.movie());
                int seen = genreCount.getOrDefault(primary, 0);
                double penalty = seen >= 2 ? 0.05 * (seen - 1) : 0;
                double adjusted = s.raw() - penalty;
                if (adjusted > bestAdjusted) {
                    bestAdjusted = adjusted;
                    best = s;
                }
            }
            if (best == null) {
                break;
            }
            picked.add(best);
            remaining.remove(best);
            genreCount.merge(primaryGenre(best.movie()), 1, Integer::sum);
        }
        picked.sort(Comparator.comparingDouble(Scored::raw).reversed());
        return picked;
    }

    private List<RecommendItem> toItems(List<Scored> picked, Context ctx, int userId,
                                        Map<Integer, Integer> myRatings,
                                        Map<Integer, Double> minePositive,
                                        Map<Integer, Double> neighbors,
                                        boolean coldStart, boolean hasPreference,
                                        Set<String> preferredSet, Mode mode) {
        double maxRaw = picked.stream().mapToDouble(Scored::raw).max().orElse(1);
        double minRaw = picked.stream().mapToDouble(Scored::raw).min().orElse(0);
        double span = maxRaw - minRaw;
        String strategy = mode == Mode.POPULAR ? "popular" : (coldStart ? "cold" : "hybrid");

        // 冷启动的「Top N」按真实热度排序算，而不是按多样性重排后的展示顺序
        List<Integer> byPopularity = picked.stream()
                .sorted(Comparator.comparingDouble(Scored::pop).reversed())
                .map(s -> s.movie().getId())
                .toList();
        List<RecommendItem> items = new ArrayList<>();
        for (int i = 0; i < picked.size(); i++) {
            Scored s = picked.get(i);
            RecommendItem item = new RecommendItem();
            item.setMovieId(s.movie().getId());
            item.setTitle(s.movie().getTitle());
            item.setGenre(s.movie().getGenre());
            item.setPosterPath(s.movie().getPosterPath());
            item.setPrice(s.movie().getPrice());
            item.setReleaseDate(s.movie().getReleaseDate() == null ? null : s.movie().getReleaseDate().toString());
            item.setCfScore(round(s.itemCf()));
            item.setUcfScore(round(s.userCf()));
            item.setContentScore(round(s.content()));
            item.setPopScore(round(s.pop()));
            item.setFreshScore(round(s.fresh()));
            item.setRunStatus(com.movie.util.MovieRunStatus.of(s.movie(), LocalDate.now()));
            item.setStrategy(strategy);
            double score = span < 1e-9 ? 70 : 55 + 43 * (s.raw() - minRaw) / span;
            item.setScore(Math.round(score * 10) / 10.0);
            item.setReason(reason(s, ctx, myRatings, minePositive, neighbors,
                    coldStart, hasPreference, preferredSet, mode, byPopularity.indexOf(s.movie().getId())));
            items.add(item);
        }
        return items;
    }

    private String reason(Scored s, Context ctx, Map<Integer, Integer> myRatings,
                          Map<Integer, Double> minePositive, Map<Integer, Double> neighbors,
                          boolean coldStart, boolean hasPreference, Set<String> preferredSet,
                          Mode mode, int rank) {
        if (mode == Mode.POPULAR) {
            return "热门推荐（已关闭个性化）";
        }
        if (mode == Mode.CONTENT) {
            return "因为你偏爱" + dominantGenre(s.movie().getId(), ctx.genresOf(), ctx, myRatings);
        }
        if (mode == Mode.ITEM_CF) {
            return similarReason(s.movie().getId(), ctx, minePositive, myRatings);
        }
        if (mode == Mode.USER_CF) {
            return "和你口味相近的用户也喜欢";
        }
        if (coldStart) {
            if (!hasPreference) {
                return rank < 3 ? "全站热播 Top " + (rank + 1) : "近期热门";
            }
            boolean matches = s.movie().getGenre() != null
                    && java.util.Arrays.stream(s.movie().getGenre().split(","))
                    .map(String::trim).anyMatch(preferredSet::contains);
            return matches ? "按你选择的类型推荐" : "所选类型在映较少，补充热门";
        }

        double cItem = W_ITEM_CF * s.itemCf();
        double cUser = W_USER_CF * s.userCf();
        double cContent = W_CONTENT * s.content();
        double cFresh = W_FRESH * s.fresh();
        double max = Math.max(Math.max(cItem, cUser), Math.max(cContent, cFresh));

        if (max <= 0) {
            return "近期热门";
        }
        if (max == cItem) {
            return similarReason(s.movie().getId(), ctx, minePositive, myRatings);
        }
        if (max == cUser) {
            int count = 0;
            for (Integer neighbor : neighbors.keySet()) {
                if (ctx.positiveWeights().getOrDefault(neighbor, Map.of())
                        .getOrDefault(s.movie().getId(), 0.0) > 0) {
                    count++;
                }
            }
            return count > 0 ? "和你口味相近的 " + count + " 位用户也喜欢" : "和你口味相近的用户也喜欢";
        }
        if (max == cContent) {
            return "因为你偏爱" + dominantGenre(s.movie().getId(), ctx.genresOf(), ctx, myRatings);
        }
        return "新片上映，值得一看";
    }

    private Map<String, Double> buildAffinity(Map<Integer, Double> mine, Context ctx,
                                              List<String> preferredGenres, boolean coldStart) {
        Map<String, Double> sum = new HashMap<>();
        Map<String, Double> abs = new HashMap<>();
        for (Map.Entry<Integer, Double> entry : mine.entrySet()) {
            double signed = entry.getValue();
            for (String genre : ctx.genresOf().getOrDefault(entry.getKey(), Set.of())) {
                sum.merge(genre, signed, Double::sum);
                abs.merge(genre, Math.abs(signed), Double::sum);
            }
        }
        Map<String, Double> affinity = new HashMap<>();
        for (String genre : sum.keySet()) {
            affinity.put(genre, sum.get(genre) / (abs.getOrDefault(genre, 0.0) + 3.0));
        }
        if (coldStart && preferredGenres != null) {
            for (String genre : preferredGenres) {
                if (genre == null || genre.isBlank()) {
                    continue;
                }
                String key = genre.trim();
                affinity.merge(key, PREFERRED_BOOST, Double::sum);
            }
        }
        return affinity;
    }

    private Map<Integer, Double> topNeighbors(Map<Integer, Double> sims) {
        return sims.entrySet().stream()
                .filter(e -> e.getValue() > 0.03)
                .sorted(Map.Entry.<Integer, Double>comparingByValue().reversed())
                .limit(MAX_NEIGHBORS)
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), e.getValue()), Map::putAll);
    }

    private double itemCf(int movieId, Map<Integer, Double> minePositive, Map<Long, Double> sim) {
        double num = 0;
        double den = 0;
        for (Map.Entry<Integer, Double> entry : minePositive.entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            double similarity = sim.getOrDefault(pairKey(entry.getKey(), movieId), 0.0);
            num += similarity * entry.getValue();
            den += entry.getValue();
        }
        return den == 0 ? 0 : Math.min(1.0, num / den / 0.55);
    }

    private double userCf(int movieId, Context ctx, Map<Integer, Double> neighbors) {
        double num = 0;
        double den = 0;
        for (Map.Entry<Integer, Double> entry : neighbors.entrySet()) {
            double weight = ctx.positiveWeights().getOrDefault(entry.getKey(), Map.of())
                    .getOrDefault(movieId, 0.0);
            if (weight <= 0) {
                continue;
            }
            num += entry.getValue() * weight;
            den += entry.getValue();
        }
        return den == 0 ? 0 : Math.min(1.0, num / den / 1.5);
    }

    private double contentScore(int movieId, Map<Integer, Set<String>> genresOf,
                                Map<String, Double> affinity,
                                boolean hasPreference, Set<String> preferred) {
        Set<String> genres = genresOf.getOrDefault(movieId, Set.of());
        if (genres.isEmpty()) {
            return 0.5;
        }
        // 用户明确选了类型时，不在所选类型里的候选直接压到很低，避免「选了科幻却推喜剧」
        if (hasPreference && genres.stream().noneMatch(preferred::contains)) {
            return 0.15;
        }
        double mean = 0;
        for (String genre : genres) {
            mean += affinity.getOrDefault(genre, 0.0);
        }
        mean /= genres.size();
        return 1.0 / (1.0 + Math.exp(-1.8 * mean));
    }

    /** 新鲜度：开画 45 天内接近 1，之后指数衰减；未开画给 0.5 */
    private double freshness(Movie movie, LocalDate today) {
        if (movie.getRunStart() == null) {
            return 0.2;
        }
        long days = ChronoUnit.DAYS.between(movie.getRunStart(), today);
        if (days < 0) {
            return 0.5;
        }
        return Math.exp(-days / 45.0);
    }

    private String dominantGenre(int movieId, Map<Integer, Set<String>> genresOf, Context ctx,
                                 Map<Integer, Integer> myRatings) {
        String best = "剧情";
        double bestVal = Double.NEGATIVE_INFINITY;
        for (String genre : genresOf.getOrDefault(movieId, Set.of())) {
            double value = affinityOf(genre, ctx, myRatings);
            if (value > bestVal) {
                bestVal = value;
                best = genre;
            }
        }
        return best;
    }

    /** 用该类型下的历史平均评分（相对 3 星）估算偏好，供理由文案使用 */
    private double affinityOf(String genre, Context ctx, Map<Integer, Integer> myRatings) {
        double sum = 0;
        int count = 0;
        for (Map.Entry<Integer, Integer> entry : myRatings.entrySet()) {
            if (ctx.genresOf().getOrDefault(entry.getKey(), Set.of()).contains(genre)) {
                sum += entry.getValue() - 3.0;
                count++;
            }
        }
        return count == 0 ? 0 : sum / (count + 3.0);
    }

    private String similarReason(int movieId, Context ctx, Map<Integer, Double> minePositive,
                                 Map<Integer, Integer> myRatings) {
        int bestMovie = -1;
        double best = 0;
        for (Integer watched : minePositive.keySet()) {
            double sim = ctx.itemSim().getOrDefault(pairKey(watched, movieId), 0.0);
            if (sim > best) {
                best = sim;
                bestMovie = watched;
            }
        }
        if (bestMovie > 0 && ctx.movieMap().containsKey(bestMovie)) {
            String title = ctx.movieMap().get(bestMovie).getTitle();
            if (title.length() > 9) {
                title = title.substring(0, 9) + "…";
            }
            Integer rating = myRatings.get(bestMovie);
            return rating != null && rating >= 4
                    ? "因为你给《" + title + "》打了 " + rating + " 星"
                    : "喜欢《" + title + "》的人也在看";
        }
        return "近期热门";
    }

    private String primaryGenre(Movie movie) {
        if (movie.getGenre() == null || movie.getGenre().isBlank()) {
            return "未分类";
        }
        return movie.getGenre().split(",")[0].trim();
    }

    private static long pairKey(int a, int b) {
        int x = Math.min(a, b);
        int y = Math.max(a, b);
        return (long) x * 100000 + y;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    /** 供评估脚本构造候选集使用：目录中的全部影片 */
    public List<Movie> allOf(Context ctx) {
        return new ArrayList<>(ctx.catalog());
    }

    /** 计算数据集中的类型集合，供冷启动偏好过滤 */
    public Set<String> allGenres(Context ctx) {
        Set<String> genres = new HashSet<>();
        for (Set<String> set : ctx.genresOf().values()) {
            genres.addAll(set);
        }
        return genres;
    }
}
