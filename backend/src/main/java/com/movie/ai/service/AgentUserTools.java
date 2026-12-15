package com.movie.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.ai.entity.MovieAiSummary;
import com.movie.ai.mapper.MovieAiSummaryMapper;
import com.movie.dto.RecommendItem;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.Review;
import com.movie.entity.Screening;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.ReviewMapper;
import com.movie.mapper.ScreeningMapper;
import com.movie.service.RecommendService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 助手里的「用户相关工具」：个性化推荐、我的订单、影片口碑。
 * 从 AgentToolExecutor 拆出，避免单文件超过 400 行；只做查询，不参与编排。
 */
@Service
@RequiredArgsConstructor
public class AgentUserTools {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final MovieMapper movieMapper;
    private final ScreeningMapper screeningMapper;
    private final ReviewMapper reviewMapper;
    private final MovieAiSummaryMapper summaryMapper;
    private final RecommendService recommendService;
    private final OrderMapper orderMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 调用站内推荐算法，返回片名、匹配度与理由；未登录走热门榜 */
    public String recommendations(Map<String, Object> args, List<Map<String, Object>> steps,
                                   Integer userId) throws Exception {
        int limit = intArg(args.get("limit"));
        if (limit <= 0) {
            limit = 3;
        }
        limit = Math.min(limit, 5);
        String genre = str(args.get("genre"));
        List<String> preferred = genre.isBlank() ? List.of() : List.of(genre);
        boolean loggedIn = userId != null && userId > 0;

        // 未登录也走「冷启动」分支（热度 + 内容），而不是 POPULAR 模式，
        // 这样理由会是「近期热门」，不会出现「已关闭个性化」这种对游客无意义的文案
        List<RecommendItem> items = recommendService.recommend(loggedIn ? userId : 0,
                Math.max(12, limit * 3), true, preferred);
        if (!genre.isBlank()) {
            List<RecommendItem> filtered = items.stream()
                    .filter(item -> item.getGenre() != null && item.getGenre().contains(genre))
                    .toList();
            if (!filtered.isEmpty()) {
                items = filtered;
            }
        }
        if (items.size() > limit) {
            items = new ArrayList<>(items.subList(0, limit));
        }

        List<Map<String, Object>> movies = new ArrayList<>();
        for (RecommendItem item : items) {
            Map<String, Object> movie = new LinkedHashMap<>();
            movie.put("movieId", item.getMovieId());
            movie.put("title", item.getTitle());
            movie.put("genre", item.getGenre());
            movie.put("score", item.getScore());
            movie.put("reason", item.getReason());
            movie.put("runStatus", item.getRunStatus());
            movies.add(movie);
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "get_recommendations");
        step.put("label", "调用推荐算法");
        step.put("args", args);
        step.put("count", movies.size());
        step.put("summary", movies.isEmpty() ? "暂无推荐"
                : "推荐 " + movies.size() + " 部（" + (loggedIn ? "个性化" : "热门") + "）");
        step.put("movies", movies);
        steps.add(step);

        String strategy = items.isEmpty() ? "cold" : items.get(0).getStrategy();
        return objectMapper.writeValueAsString(Map.of(
                "strategy", strategy,
                "movies", movies));
    }

    /** 当前登录用户最近的订单；未登录不返回任何数据 */
    public String myOrders(Map<String, Object> args, List<Map<String, Object>> steps,
                            Integer userId) throws Exception {
        if (userId == null || userId <= 0) {
            return errorStep(steps, "get_my_orders", "查询我的订单", args, "请先登录后查看订单");
        }
        String status = normalizeOrderStatus(str(args.get("status")));
        LambdaQueryWrapper<Order> query = Wrappers.<Order>lambdaQuery()
                .eq(Order::getUserId, userId);
        if (!status.isBlank()) {
            query.eq(Order::getStatus, status);
        }
        query.orderByDesc(Order::getCreateTime).last("limit 5");
        List<Order> orders = orderMapper.selectList(query);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Order order : orders) {
            Screening screening = order.getScreeningId() == null ? null
                    : screeningMapper.selectById(order.getScreeningId());
            Movie movie = order.getMovieId() == null ? null : movieMapper.selectById(order.getMovieId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("orderId", order.getId());
            item.put("movie", movie == null ? "" : movie.getTitle());
            item.put("date", screening == null || screening.getStartTime() == null ? ""
                    : screening.getStartTime().toLocalDate().toString());
            item.put("time", screening == null || screening.getStartTime() == null ? ""
                    : screening.getStartTime().format(TIME_FMT));
            item.put("hall", screening == null ? "" : screening.getHallNumber());
            item.put("seats", order.getSeatNumber());
            item.put("total", order.getTotalPrice());
            item.put("status", statusText(order.getStatus()));
            item.put("createdAt", order.getCreateTime() == null ? ""
                    : order.getCreateTime().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
            items.add(item);
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "get_my_orders");
        step.put("label", "查询我的订单");
        step.put("args", args);
        step.put("count", items.size());
        step.put("summary", items.isEmpty() ? "没有查到订单" : "最近 " + items.size() + " 笔订单");
        steps.add(step);

        return objectMapper.writeValueAsString(Map.of("orders", items));
    }

    private String normalizeOrderStatus(String raw) {
        return switch (raw) {
            case "待支付" -> "pending";
            case "已支付" -> "paid";
            case "已出票" -> "ticketed";
            case "已完成" -> "completed";
            case "已取消" -> "cancelled";
            default -> raw;
        };
    }

    private String statusText(String code) {
        if (code == null) {
            return "未知";
        }
        return switch (code) {
            case "pending" -> "待支付";
            case "paid" -> "已支付";
            case "ticketed" -> "已出票";
            case "completed" -> "已完成";
            case "cancelled" -> "已取消";
            default -> code;
        };
    }

    /** 影片口碑：评分分布 + 正负典型评论 + 已生成的 AI 摘要 */
    public String reviewSummary(Map<String, Object> args, List<Map<String, Object>> steps) throws Exception {
        Integer movieId = intArg(args.get("movieId"));
        Movie movie = movieId <= 0 ? null : movieMapper.selectById(movieId);
        if (movie == null) {
            return errorStep(steps, "get_movie_reviews", "查询口碑", args,
                    "影片不存在，请先调用 search_movies 查询影片编号后再试");
        }

        List<Review> reviews = reviewMapper.selectList(Wrappers.<Review>lambdaQuery()
                .eq(Review::getMovieId, movieId)
                .orderByDesc(Review::getCreateTime)
                .last("limit 30"));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("movieId", movieId);
        data.put("title", movie.getTitle());
        data.put("reviewCount", reviews.size());

        if (reviews.isEmpty()) {
            data.put("avgRating", 0);
            data.put("summary", "该影片还没有用户评论，可以如实说明暂无口碑数据");
        } else {
            double avg = reviews.stream()
                    .mapToInt(r -> r.getRating() == null ? 0 : r.getRating())
                    .average().orElse(0);
            Map<String, Object> dist = new LinkedHashMap<>();
            for (int star = 5; star >= 1; star--) {
                final int current = star;
                dist.put(current + "星", (int) reviews.stream()
                        .filter(r -> r.getRating() != null && r.getRating() == current).count());
            }
            data.put("avgRating", Math.round(avg * 10) / 10.0);
            data.put("distribution", dist);
            data.put("positive", pickReviews(reviews, true));
            data.put("negative", pickReviews(reviews, false));
        }

        MovieAiSummary cached = summaryMapper.selectOne(Wrappers.<MovieAiSummary>lambdaQuery()
                .eq(MovieAiSummary::getMovieId, movieId)
                .orderByDesc(MovieAiSummary::getCreateTime)
                .last("limit 1"));
        if (cached != null && cached.getSummaryText() != null && !cached.getSummaryText().isBlank()) {
            try {
                data.put("aiSummary", objectMapper.readValue(cached.getSummaryText(), Map.class));
            } catch (Exception ignored) {
                // 摘要格式异常时忽略，不影响评论数据的返回
            }
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "get_movie_reviews");
        step.put("label", "查询口碑");
        step.put("args", args);
        step.put("count", reviews.size());
        step.put("summary", reviews.isEmpty()
                ? movie.getTitle() + " 暂无评论"
                : movie.getTitle() + " " + reviews.size() + " 条评论 · 均分 " + data.get("avgRating"));
        steps.add(step);

        return objectMapper.writeValueAsString(data);
    }

    /** 按评分挑出正面（4-5 星）或负面（1-2 星）的代表性评论 */
    private List<String> pickReviews(List<Review> reviews, boolean positive) {
        return reviews.stream()
                .filter(r -> r.getRating() != null && (positive ? r.getRating() >= 4 : r.getRating() <= 2))
                .filter(r -> r.getContent() != null && r.getContent().trim().length() >= 6)
                .sorted((a, b) -> positive
                        ? b.getRating() - a.getRating()
                        : a.getRating() - b.getRating())
                .limit(2)
                .map(r -> clip(r.getContent(), 60))
                .toList();
    }

    private String clip(String text, int max) {
        String cleaned = text.replaceAll("\\s+", " ").trim();
        return cleaned.length() > max ? cleaned.substring(0, max) + "…" : cleaned;
    }

    private String errorStep(List<Map<String, Object>> steps, String tool, String label,
                             Map<String, Object> args, String message) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", tool);
        step.put("label", label);
        step.put("args", args);
        step.put("count", 0);
        step.put("summary", message);
        steps.add(step);
        return "{\"error\":\"" + message + "\"}";
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Integer intArg(Object value) {
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
