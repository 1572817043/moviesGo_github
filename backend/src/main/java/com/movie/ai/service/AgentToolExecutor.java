package com.movie.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.entity.Movie;
import com.movie.entity.Screening;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.ScreeningMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 购票助手的工具执行器：只负责「一个工具一次查询」，
 * 不参与多轮编排，也不生成自然语言。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentToolExecutor {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private final MovieMapper movieMapper;
    private final ScreeningMapper screeningMapper;
    private final AiSeatService seatService;
    private final AgentUserTools userTools;
    private final AgentSessionMemory sessionMemory;
    private final AgentPolicyTools policyTools;
    private final AgentOrderTools orderTools;
    private final AgentToolCache toolCache;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public String execute(String name, String argsJson, List<Map<String, Object>> steps,
                          Integer userId, String sessionKey) {
        Map<String, Object> args = new LinkedHashMap<>();
        try {
            if (argsJson != null && !argsJson.isBlank()) {
                args = objectMapper.readValue(argsJson, Map.class);
            }
        } catch (Exception ignored) {
            // 参数解析失败时按空参数处理，让工具自己给出兜底结果
        }

        String cacheKey = name + "|" + (argsJson == null ? "" : argsJson.trim());
        long ttl = AgentToolCache.ttl(name);
        if (ttl > 0) {
            String hit = toolCache.get(cacheKey);
            if (hit != null) {
                steps.add(Map.of("tool", name, "args", args, "summary", "复用刚刚的查询结果"));
                return hit;
            }
        }

        Exception last = null;
        // 数据库/网络抖动重试一次；参数错误重试无意义，直接走兜底
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String output = runTool(name, args, steps, userId, sessionKey);
                if (ttl > 0) {
                    toolCache.put(cacheKey, output, ttl);
                }
                return output;
            } catch (IllegalArgumentException e) {
                last = e;
                break;
            } catch (Exception e) {
                last = e;
                log.warn("[AI工具] {} 第 {} 次执行失败：{}", name, attempt + 1, e.getMessage());
            }
        }

        String msg = last == null ? "未知错误"
                : (last.getMessage() == null ? last.getClass().getSimpleName() : last.getMessage());
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", name);
        step.put("args", args);
        step.put("summary", "执行失败：" + msg);
        steps.add(step);

        try {
            return objectMapper.writeValueAsString(Map.of("error", msg, "message", "系统暂时查不到这条数据，请稍后再试"));
        } catch (Exception e) {
            return "{\"error\":\"tool failed\"}";
        }
    }
    private String runTool(String name, Map<String, Object> args, List<Map<String, Object>> steps,
                           Integer userId, String sessionKey) throws Exception {
        return switch (name) {
            case "search_movies" -> searchMovies(args, steps, sessionKey);
            case "list_screenings" -> listScreenings(args, steps, sessionKey);
            case "draft_order" -> draftOrder(args, steps, sessionKey);
            case "get_seat_status" -> seatStatus(args, steps);
            case "get_movie_reviews" -> userTools.reviewSummary(args, steps);
            case "get_recommendations" -> userTools.recommendations(args, steps, userId);
            case "get_my_orders" -> userTools.myOrders(args, steps, userId);
            case "search_policy" -> policyTools.searchPolicy(args, steps);
            case "get_order_detail" -> orderTools.detail(args, steps, userId);
            case "get_refund_quote" -> orderTools.quote(args, steps, userId, sessionKey);
            case "refund_order" -> orderTools.refund(args, steps, userId, sessionKey);
            case "list_my_coupons" -> orderTools.coupons(args, steps, userId);
            case "list_claimable_coupons" -> orderTools.claimable(args, steps, userId);
            case "claim_coupon" -> orderTools.claimCoupon(args, steps, userId);
            default -> "{\"error\":\"未知工具 " + name + "\"}";
        };
    }
    private String searchMovies(Map<String, Object> args, List<Map<String, Object>> steps,
                                String sessionKey) throws Exception {
        String keyword = str(args.get("keyword"));
        String genre = str(args.get("genre"));

        LambdaQueryWrapper<Movie> query = Wrappers.<Movie>lambdaQuery();
        if (!keyword.isBlank()) {
            query.and(w -> w.like(Movie::getTitle, keyword)
                    .or().like(Movie::getCast, keyword)
                    .or().like(Movie::getDirector, keyword));
        }
        if (!genre.isBlank()) {
            query.like(Movie::getGenre, genre);
        }
        query.last("limit 6");

        List<Movie> movies = movieMapper.selectList(query);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Movie movie : movies) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("movieId", movie.getId());
            item.put("title", movie.getTitle());
            item.put("genre", movie.getGenre());
            item.put("duration", movie.getDuration());
            item.put("price", movie.getPrice());
            // 让模型知道影片是否还在档期内，避免给已下映影片编场次
            item.put("runStatus", com.movie.util.MovieRunStatus.of(movie, LocalDate.now()));
            item.put("runEnd", movie.getRunEnd() == null ? null : movie.getRunEnd().toString());
            items.add(item);
        }
        // 只命中一部时记住它，用户下一句说“那部/这部”就不用再搜
        if (movies.size() == 1) {
            sessionMemory.rememberMovie(sessionKey, movies.get(0).getId(), movies.get(0).getTitle());
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "search_movies");
        step.put("label", "检索影片");
        step.put("args", args);
        step.put("count", items.size());
        step.put("summary", items.isEmpty() ? "没有匹配的影片" : "命中 " + items.size() + " 部影片");
        step.put("movies", items);
        steps.add(step);

        return objectMapper.writeValueAsString(Map.of("movies", items));
    }
    private String listScreenings(Map<String, Object> args, List<Map<String, Object>> steps,
                                  String sessionKey) throws Exception {
        Integer movieId = intArg(args.get("movieId"));
        String dateText = str(args.get("date"));

        LocalDate date;
        try {
            date = dateText.isBlank() ? LocalDate.now() : LocalDate.parse(dateText);
        } catch (Exception e) {
            date = LocalDate.now();
        }

        LocalDateTime from = date.atStartOfDay();
        if (date.equals(LocalDate.now())) {
            from = LocalDateTime.now();
        }
        LocalDateTime to = date.plusDays(1).atStartOfDay();

        List<Screening> screenings = screeningMapper.selectList(Wrappers.<Screening>lambdaQuery()
                .eq(Screening::getMovieId, movieId)
                .ge(Screening::getStartTime, from)
                .lt(Screening::getStartTime, to)
                .orderByAsc(Screening::getStartTime)
                .last("limit 8"));

        List<Map<String, Object>> items = new ArrayList<>();
        Movie targetMovie = movieMapper.selectById(movieId);
        for (Screening screening : screenings) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("screeningId", screening.getId());
            item.put("movieId", movieId);
            item.put("movie", targetMovie == null ? "" : targetMovie.getTitle());
            item.put("time", screening.getStartTime() == null ? "" : screening.getStartTime().format(TIME_FMT));
            item.put("date", date.toString());
            item.put("hall", screening.getHallNumber());
            item.put("price", screening.getPrice());
            item.put("remaining", screening.getRemainingSeats());
            item.put("status", screening.getStatus());
            items.add(item);
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "list_screenings");
        step.put("label", "查询场次");
        step.put("args", args);
        step.put("count", items.size());
        step.put("summary", items.isEmpty() ? date + " 没有场次" : date + " 共 " + items.size() + " 场");
        // 交给前端渲染成可点选项
        step.put("screenings", items);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("date", date.toString());
        payload.put("screenings", items);

        // 当天无场次时，附上最近的可看场次，避免助手只能回答"没有"
        List<Screening> later = List.of();
        if (items.isEmpty()) {
            later = screeningMapper.selectList(Wrappers.<Screening>lambdaQuery()
                    .eq(Screening::getMovieId, movieId)
                    .ge(Screening::getStartTime, LocalDateTime.now())
                    .orderByAsc(Screening::getStartTime)
                    .last("limit 3"));
            List<Map<String, Object>> nextItems = new ArrayList<>();
            for (Screening s : later) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("screeningId", s.getId());
                item.put("movieId", movieId);
                item.put("movie", targetMovie == null ? "" : targetMovie.getTitle());
                item.put("date", s.getStartTime() == null ? "" : s.getStartTime().toLocalDate().toString());
                item.put("time", s.getStartTime() == null ? "" : s.getStartTime().format(TIME_FMT));
                item.put("hall", s.getHallNumber());
                item.put("price", s.getPrice());
                item.put("remaining", s.getRemainingSeats());
                nextItems.add(item);
            }
            if (!nextItems.isEmpty()) {
                payload.put("nextAvailable", nextItems);
                step.put("nextAvailable", nextItems);
            }
        }
        // 记住这次查到的场次，下一轮“第一场/就这个”才能落到同一个 screeningId
        if (targetMovie != null && !(screenings.isEmpty() && later.isEmpty())) {
            List<Screening> source = screenings.isEmpty() ? later : screenings;
            LocalDate memoryDate = source.get(0).getStartTime() == null
                    ? date : source.get(0).getStartTime().toLocalDate();
            sessionMemory.rememberScreenings(sessionKey, movieId, targetMovie.getTitle(),
                    memoryDate, dateLabel(memoryDate), source);
        }

        steps.add(step);
        return objectMapper.writeValueAsString(payload);
    }

    /** 把日期说成“今天/明天/后天”，其余留空，控制注入文本长度 */
    private String dateLabel(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.equals(today)) {
            return "今天";
        }
        if (date.equals(today.plusDays(1))) {
            return "明天";
        }
        if (date.equals(today.plusDays(2))) {
            return "后天";
        }
        return "";
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 座位占用概况：把"已售 / 锁定 / 各区余座"整理成模型能直接用的结构 */
    private String seatStatus(Map<String, Object> args, List<Map<String, Object>> steps) throws Exception {
        Integer screeningId = intArg(args.get("screeningId"));
        Screening screening = screeningId <= 0 ? null : screeningMapper.selectById(screeningId);
        if (screening == null) {
            return errorStep(steps, "get_seat_status", "查询座位", args,
                    "场次不存在，请先调用 list_screenings 查询有效场次编号后再试");
        }
        Map<String, Object> status = seatService.status(screening);

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "get_seat_status");
        step.put("label", "查询座位");
        step.put("args", args);
        step.put("count", 1);
        step.put("summary", screening.getHallNumber() + " 可售 " + status.get("available") + " 座（已售 "
                + status.get("paid") + "，锁定 " + status.get("locked") + "）");
        steps.add(step);

        return objectMapper.writeValueAsString(status);
    }

    private String zoneLabel(String zone) {
        if (zone == null) {
            return "不限";
        }
        return switch (zone) {
            case "front" -> "前排";
            case "back" -> "后排";
            default -> "中间";
        };
    }

    /**
     * 生成订单草稿：只读校验 + 计算金额，不锁座、不写库。
     * 前端拿到草稿后由用户点「去选座」进入真实选座流程。
     */
    private String draftOrder(Map<String, Object> args, List<Map<String, Object>> steps,
                              String sessionKey) throws Exception {
        Integer screeningId = intArg(args.get("screeningId"));
        int count = intArg(args.get("count"));
        String zone = seatService.normalizeZone(str(args.get("seatZone")));
        if (count <= 0) {
            count = 1;
        }
        count = Math.min(count, 6);

        Screening screening = screeningId <= 0 ? null : screeningMapper.selectById(screeningId);
        if (screening == null) {
            return errorStep(steps, "draft_order", "生成订单草稿", args,
                    "场次不存在，请先调用 list_screenings 查询有效场次编号后再试");
        }
        if (screening.getStartTime() != null && screening.getStartTime().isBefore(LocalDateTime.now())) {
            return errorStep(steps, "draft_order", "生成订单草稿", args, "该场次已开场，无法购票");
        }
        int remaining = screening.getRemainingSeats() == null ? 0 : screening.getRemainingSeats();
        if (remaining < count) {
            return errorStep(steps, "draft_order", "生成订单草稿", args,
                    "余座不足，当前只剩 " + remaining + " 个座位");
        }

        Movie movie = movieMapper.selectById(screening.getMovieId());
        BigDecimal unitPrice = screening.getPrice() == null ? BigDecimal.ZERO : screening.getPrice();
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(count));

        List<String> previewSeats = seatService.pick(screening, count, zone);
        if (previewSeats.size() < count) {
            return errorStep(steps, "draft_order", "生成订单草稿", args,
                    "该场次可选座位不足 " + count + " 个");
        }

        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("zone", zone);
        draft.put("zoneLabel", zoneLabel(zone));
        draft.put("previewSeats", previewSeats);
        draft.put("screeningId", screening.getId());
        draft.put("movieId", screening.getMovieId());
        draft.put("movie", movie == null ? "" : movie.getTitle());
        draft.put("date", screening.getStartTime() == null ? "" : screening.getStartTime().toLocalDate().toString());
        draft.put("time", screening.getStartTime() == null ? "" : screening.getStartTime().format(TIME_FMT));
        draft.put("hall", screening.getHallNumber());
        draft.put("unitPrice", unitPrice);
        draft.put("count", count);
        draft.put("total", total);
        draft.put("remaining", remaining);
        draft.put("seatUrl", "/seat/" + screening.getId());

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "draft_order");
        step.put("label", "生成订单草稿");
        step.put("args", args);
        step.put("count", 1);
        step.put("summary", draft.get("movie") + " " + draft.get("time") + " × " + count + " 张"
                + (zone == null ? "" : "（" + zoneLabel(zone) + "）"));
        step.put("draft", draft);
        steps.add(step);
        sessionMemory.rememberDraft(sessionKey, screening.getId(),
                movie == null ? "" : movie.getTitle(), count);

        return objectMapper.writeValueAsString(Map.of("draft", draft, "locked", false,
                "note", "草稿未锁定座位，需用户在选座页确认后下单"));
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
