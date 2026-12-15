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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 影评聚合摘要：把一部影片的评论压成结构化口碑，结果按天缓存。
 */
@Service
@RequiredArgsConstructor
public class AiSummaryService {

    private static final int MIN_REVIEWS = 3;
    private static final int MAX_REVIEWS = 30;
    private static final int CACHE_DAYS = 7;

    private final MovieMapper movieMapper;
    private final ReviewMapper reviewMapper;
    private final MovieAiSummaryMapper summaryMapper;
    private final AiChatService chatService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是一名中文影评聚合助手。你的任务是根据观众评论，归纳一部影片的口碑。
            只输出一个 JSON 对象，不要输出解释、不要使用 markdown 代码块。JSON 字段如下：
            pros: 字符串数组，2 到 4 项，概括观众认可的方面
            cons: 字符串数组，1 到 3 项，概括观众批评的方面
            audience: 字符串，一句话说明适合什么人看
            sentiment: 对象，含 positive、negative、neutral 三个整数，表示各类评价的百分比，三者相加为 100
            verdict: 字符串，一句话总结，不超过 40 字
            要求：如果评论意见分歧明显，必须在 pros 与 cons 中同时体现，不要只写正面。
            """;

    public Map<String, Object> getSummary(Integer movieId, boolean refresh) {
        Movie movie = movieMapper.selectById(movieId);
        if (movie == null) {
            throw new IllegalArgumentException("影片不存在");
        }

        List<Review> reviews = reviewMapper.selectList(Wrappers.<Review>lambdaQuery()
                .eq(Review::getMovieId, movieId)
                .orderByDesc(Review::getCreateTime)
                .last("limit " + MAX_REVIEWS));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("movieId", movieId);

        if (reviews.size() < MIN_REVIEWS) {
            result.put("available", false);
            result.put("message", "评论数量不足（当前 " + reviews.size() + " 条），至少需要 " + MIN_REVIEWS + " 条");
            return result;
        }

        double avg = reviews.stream().mapToInt(r -> r.getRating() == null ? 0 : r.getRating()).average().orElse(0);

        MovieAiSummary cached = summaryMapper.selectOne(Wrappers.<MovieAiSummary>lambdaQuery()
                .eq(MovieAiSummary::getMovieId, movieId)
                .last("limit 1"));

        boolean cacheValid = !refresh
                && cached != null
                && cached.getExpireTime() != null
                && cached.getExpireTime().isAfter(LocalDateTime.now())
                && cached.getReviewCount() != null
                && cached.getReviewCount() == reviews.size();

        if (cacheValid) {
            result.put("available", true);
            result.put("cached", true);
            result.put("reviewCount", reviews.size());
            result.put("avgRating", Math.round(avg * 10) / 10.0);
            result.put("model", cached.getModel());
            result.put("createdAt", cached.getCreateTime());
            result.putAll(parse(cached.getSummaryText()));
            result.put("localSentiment", localSentiment(reviews));
            return result;
        }

        String userPrompt = buildPrompt(movie, reviews, avg);
        AiChatService.ChatResult chat = chatService.chat("summary", SYSTEM_PROMPT, userPrompt);

        Map<String, Object> parsed = parse(chat.getContent());

        MovieAiSummary record = cached == null ? new MovieAiSummary() : cached;
        record.setMovieId(movieId);
        record.setSummaryText(toJson(parsed));
        record.setReviewCount(reviews.size());
        record.setModel(chat.getModel());
        record.setCreateTime(LocalDateTime.now());
        record.setExpireTime(LocalDateTime.now().plusDays(CACHE_DAYS));
        if (record.getId() == null) {
            summaryMapper.insert(record);
        } else {
            summaryMapper.updateById(record);
        }

        result.put("available", true);
        result.put("cached", false);
        result.put("reviewCount", reviews.size());
        result.put("avgRating", Math.round(avg * 10) / 10.0);
        result.put("model", chat.getModel());
        result.put("latencyMs", chat.getLatencyMs());
        result.put("tokens", chat.getPromptTokens() + chat.getCompletionTokens());
        result.putAll(parsed);
        result.put("localSentiment", localSentiment(reviews));
        return result;
    }

    /**
     * 同一批评论用本地情感词典算一遍，和模型给出的 sentiment 并列返回，
     * 前端可以展示"算法测算 vs 模型判断"，论文里也是这组对照数据。
     */
    private Map<String, Object> localSentiment(List<Review> reviews) {
        int positive = 0;
        int negative = 0;
        int neutral = 0;
        int covered = 0;
        double sum = 0;
        for (Review review : reviews) {
            SentimentAnalyzer.Result result = SentimentAnalyzer.analyze(review.getContent());
            switch (result.polarity()) {
                case positive -> positive++;
                case negative -> negative++;
                default -> neutral++;
            }
            if (result.hits() > 0) {
                covered++;
            }
            sum += result.score();
        }
        int total = Math.max(reviews.size(), 1);
        int p = Math.round(positive * 100f / total);
        int n = Math.round(negative * 100f / total);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("positive", p);
        map.put("negative", n);
        map.put("neutral", Math.max(100 - p - n, 0));
        map.put("score100", reviews.isEmpty() ? 50 : SentimentAnalyzer.toScore100(sum / reviews.size()));
        map.put("reviews", reviews.size());
        map.put("coverage", reviews.isEmpty() ? 0 : Math.round(covered * 1000.0 / reviews.size()) / 10.0);
        map.put("method", "情感词典 + 否定翻转 + 程度加权");
        return map;
    }

    private String buildPrompt(Movie movie, List<Review> reviews, double avg) {
        StringBuilder sb = new StringBuilder();
        sb.append("影片：").append(movie.getTitle()).append("\n");
        if (movie.getGenre() != null) {
            sb.append("类型：").append(movie.getGenre()).append("\n");
        }
        if (movie.getDirector() != null) {
            sb.append("导演：").append(movie.getDirector()).append("\n");
        }
        sb.append("平均分：").append(String.format("%.1f", avg)).append("（满分 5）\n");
        sb.append("共 ").append(reviews.size()).append(" 条评论：\n");
        for (Review r : reviews) {
            sb.append("- ").append(r.getRating()).append(" 分：").append(safe(r.getContent())).append("\n");
        }
        sb.append("\n请按要求输出 JSON。");
        return sb.toString();
    }

    /** 容错解析：模型偶尔会带 markdown 代码块或前后多余文字 */
    private Map<String, Object> parse(String raw) {
        Map<String, Object> view = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            view.put("pros", List.of());
            view.put("cons", List.of());
            view.put("audience", "");
            view.put("sentiment", Map.of("positive", 0, "negative", 0, "neutral", 100));
            view.put("verdict", "模型未返回内容");
            view.put("parseOk", false);
            return view;
        }
        String text = raw.trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            text = text.substring(start, end + 1);
        }
        try {
            JsonNode node = objectMapper.readTree(text);
            view.put("pros", toList(node.path("pros")));
            view.put("cons", toList(node.path("cons")));
            view.put("audience", node.path("audience").asText(""));
            JsonNode sentiment = node.path("sentiment");
            view.put("sentiment", Map.of(
                    "positive", sentiment.path("positive").asInt(0),
                    "negative", sentiment.path("negative").asInt(0),
                    "neutral", sentiment.path("neutral").asInt(0)
            ));
            view.put("verdict", node.path("verdict").asText(""));
            view.put("parseOk", true);
        } catch (Exception e) {
            // 解析失败时保留原文，前端降级展示
            view.put("pros", List.of());
            view.put("cons", List.of());
            view.put("audience", "");
            view.put("sentiment", Map.of("positive", 0, "negative", 0, "neutral", 100));
            view.put("verdict", raw.length() > 120 ? raw.substring(0, 120) + "..." : raw);
            view.put("parseOk", false);
        }
        return view;
    }

    private List<String> toList(JsonNode array) {
        List<String> items = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode item : array) {
                String value = item.asText("");
                if (!value.isBlank()) {
                    items.add(value);
                }
            }
        }
        return items;
    }

    private String toJson(Map<String, Object> view) {
        try {
            return objectMapper.writeValueAsString(view);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String safe(String text) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }
}
