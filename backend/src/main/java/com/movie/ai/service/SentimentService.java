package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.ai.algorithm.SentimentAnalyzer;
import com.movie.ai.entity.MovieAiSummary;
import com.movie.ai.mapper.MovieAiSummaryMapper;
import com.movie.entity.Movie;
import com.movie.entity.Review;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.ReviewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 影评情感统计：用本地词典算法算出好评率，并与模型给出的 sentiment 做对照。
 * 对照组数据用于论文第 5 章：同一批评论，自实现算法 vs 大模型结论差多少。
 */
@Service
@RequiredArgsConstructor
public class SentimentService {

    private final ReviewMapper reviewMapper;
    private final MovieMapper movieMapper;
    private final MovieAiSummaryMapper summaryMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 单部影片的逐条判定 + 分布 + 与星级的一致率 */
    public Map<String, Object> analyzeMovie(Integer movieId, int limit) {
        Movie movie = movieMapper.selectById(movieId);
        if (movie == null) {
            throw new IllegalArgumentException("影片不存在");
        }
        List<Review> reviews = reviewMapper.selectList(Wrappers.<Review>lambdaQuery()
                .eq(Review::getMovieId, movieId)
                .orderByDesc(Review::getCreateTime)
                .last("limit " + Math.max(1, Math.min(limit, 200))));

        int positive = 0;
        int negative = 0;
        int neutral = 0;
        int agree = 0;
        int covered = 0;
        double sum = 0;
        List<Map<String, Object>> rows = new ArrayList<>();

        for (Review review : reviews) {
            SentimentAnalyzer.Result result = SentimentAnalyzer.analyze(review.getContent());
            switch (result.polarity()) {
                case positive -> positive++;
                case negative -> negative++;
                default -> neutral++;
            }
            sum += result.score();
            if (result.hits() > 0) {
                covered++;
            }
            String starPolarity = starPolarity(review.getRating());
            boolean match = starPolarity.equals(result.polarity().name());
            if (match) {
                agree++;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reviewId", review.getId());
            row.put("rating", review.getRating());
            row.put("text", brief(review.getContent(), 70));
            row.put("score", result.score());
            row.put("polarity", result.polarity().name());
            row.put("starPolarity", starPolarity);
            row.put("match", match);
            row.put("hits", result.hits());
            row.put("detail", result.detail());
            rows.add(row);
        }

        int total = reviews.size();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("movieId", movieId);
        view.put("title", movie.getTitle());
        view.put("total", total);
        view.put("counts", counts(positive, negative, neutral));
        view.put("distribution", percent(positive, negative, neutral, total));
        view.put("avgScore", total == 0 ? 0 : round(sum / total));
        view.put("score100", total == 0 ? 50 : SentimentAnalyzer.toScore100(sum / total));
        view.put("starAgreement", Map.of(
                "agree", agree,
                "total", total,
                "rate", total == 0 ? 0 : Math.round(agree * 1000.0 / total) / 10.0));
        view.put("coverage", total == 0 ? 0 : Math.round(covered * 1000.0 / total) / 10.0);
        // 只把分歧最大的几条附在末尾，方便人工复核判定是否合理
        rows.sort(Comparator.comparing((Map<String, Object> r) -> !(Boolean) r.get("match")));
        view.put("reviews", rows.size() > 20 ? rows.subList(0, 20) : rows);
        return view;
    }

    /** 全站对照：本地算法 vs 模型 sentiment */
    public Map<String, Object> overview() {
        List<Movie> movies = movieMapper.selectList(null);
        Map<Integer, MovieAiSummary> cached = new LinkedHashMap<>();
        for (MovieAiSummary s : summaryMapper.selectList(null)) {
            cached.put(s.getMovieId(), s);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int within10 = 0;
        int majorityAgree = 0;
        int compared = 0;
        double diffSum = 0;
        int starAgree = 0;
        int starTotal = 0;
        int coveredAll = 0;

        for (Movie movie : movies) {
            List<Review> reviews = reviewMapper.selectList(Wrappers.<Review>lambdaQuery()
                    .eq(Review::getMovieId, movie.getId()));
            if (reviews.size() < 3) {
                continue;
            }
            int positive = 0;
            int negative = 0;
            int neutral = 0;
            int agree = 0;
            for (Review review : reviews) {
                SentimentAnalyzer.Result r = SentimentAnalyzer.analyze(review.getContent());
                switch (r.polarity()) {
                    case positive -> positive++;
                    case negative -> negative++;
                    default -> neutral++;
                }
                if (r.hits() > 0) {
                    coveredAll++;
                }
                if (starPolarity(review.getRating()).equals(r.polarity().name())) {
                    agree++;
                }
            }
            starAgree += agree;
            starTotal += reviews.size();

            Map<String, Object> local = percent(positive, negative, neutral, reviews.size());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("movieId", movie.getId());
            row.put("title", movie.getTitle());
            row.put("reviews", reviews.size());
            row.put("local", local);
            row.put("starAgreement", Math.round(agree * 1000.0 / reviews.size()) / 10.0);

            MovieAiSummary summary = cached.get(movie.getId());
            JsonNode sentiment = summary == null ? null : readSentiment(summary.getSummaryText());
            if (sentiment != null) {
                int modelPositive = sentiment.path("positive").asInt(0);
                int localPositive = (Integer) local.get("positive");
                int diff = Math.abs(modelPositive - localPositive);
                row.put("model", Map.of(
                        "positive", modelPositive,
                        "negative", sentiment.path("negative").asInt(0),
                        "neutral", sentiment.path("neutral").asInt(0)));
                row.put("diff", diff);
                compared++;
                diffSum += diff;
                if (diff <= 10) {
                    within10++;
                }
                if (majority(localPositive, (Integer) local.get("negative"), (Integer) local.get("neutral"))
                        .equals(majority(modelPositive,
                                sentiment.path("negative").asInt(0),
                                sentiment.path("neutral").asInt(0)))) {
                    majorityAgree++;
                }
            }
            rows.add(row);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (Integer) r.get("diff") == null ? 999 : (Integer) r.get("diff")).reversed());

        Map<String, Object> aggregate = new LinkedHashMap<>();
        aggregate.put("movies", rows.size());
        aggregate.put("compared", compared);
        aggregate.put("meanAbsDiff", compared == 0 ? 0 : Math.round(diffSum / compared * 10) / 10.0);
        aggregate.put("within10Points", compared == 0 ? 0 : Math.round(within10 * 1000.0 / compared) / 10.0);
        aggregate.put("majorityAgree", compared == 0 ? 0 : Math.round(majorityAgree * 1000.0 / compared) / 10.0);
        aggregate.put("starAgreement", starTotal == 0 ? 0 : Math.round(starAgree * 1000.0 / starTotal) / 10.0);
        aggregate.put("coverage", starTotal == 0 ? 0 : Math.round(coveredAll * 1000.0 / starTotal) / 10.0);
        aggregate.put("reviews", starTotal);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("aggregate", aggregate);
        view.put("rows", rows);
        return view;
    }

    private JsonNode readSentiment(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json).path("sentiment");
            return node.isMissingNode() ? null : node;
        } catch (Exception e) {
            return null;
        }
    }

    private String majority(int positive, int negative, int neutral) {
        if (positive >= negative && positive >= neutral) {
            return "positive";
        }
        return negative >= neutral ? "negative" : "neutral";
    }

    private String starPolarity(Integer rating) {
        int r = rating == null ? 3 : rating;
        if (r >= 4) {
            return "positive";
        }
        return r == 3 ? "neutral" : "negative";
    }

    private Map<String, Object> counts(int positive, int negative, int neutral) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("positive", positive);
        map.put("negative", negative);
        map.put("neutral", neutral);
        return map;
    }

    private Map<String, Object> percent(int positive, int negative, int neutral, int total) {
        Map<String, Object> map = new LinkedHashMap<>();
        int t = Math.max(total, 1);
        int p = Math.round(positive * 100f / t);
        int n = Math.round(negative * 100f / t);
        map.put("positive", p);
        map.put("negative", n);
        map.put("neutral", Math.max(100 - p - n, 0));
        return map;
    }

    private String brief(String text, int max) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() <= max ? clean : clean.substring(0, max) + "…";
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
