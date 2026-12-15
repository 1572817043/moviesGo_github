package com.movie.ai.admin;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 管理端 AI 上片的三个工具：豆瓣搜索、读取资料、生成草案。
 * 只做查询和预览，真正的写库在 AdminMovieCommitService。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMovieTools {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern CN_DATE = Pattern.compile("(\\d{4})\\s*[年/-]\\s*(\\d{1,2})\\s*[月/-]\\s*(\\d{1,2})");
    private static final LocalDate DEFAULT_RUN_END = LocalDate.of(2027, 6, 30);

    private final DoubanMovieService douban;
    private final AdminMoviePlanService planService;
    private final AdminMovieDraftStore draftStore;
    private final TrailerJobService trailerJobs;
    private final AdminAssetService assetService;
    private final MovieMapper movieMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public static class Context {
        final Integer adminId;
        final Map<String, Map<String, Object>> details = new HashMap<>();
        Map<String, Object> lastDraftView;

        public Context(Integer adminId) {
            this.adminId = adminId;
        }
    }

    private record ScheduleSpec(String title, LocalDate releaseDate, LocalDate runStart, LocalDate runEnd,
                                int duration, BigDecimal price, List<String> halls, int showsPerDay,
                                boolean replaceOld) {
    }

    public String execute(String name, String argsJson, List<Map<String, Object>> steps, Context ctx) {
        Map<String, Object> args = parseArgs(argsJson);
        try {
            return switch (name) {
                case "search_movie_online" -> search(args, steps);
                case "get_movie_detail" -> detail(args, steps, ctx);
                case "create_movie_draft" -> createDraft(args, steps, ctx);
                default -> error("未知工具 " + name);
            };
        } catch (IllegalArgumentException e) {
            addStep(steps, name, args, "参数不正确：" + e.getMessage(), null);
            return error(e.getMessage());
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("[AI上片] 工具 {} 失败：{}", name, msg);
            addStep(steps, name, args, "执行失败：" + brief(msg), null);
            return error("暂时查不到这部影片的资料，请稍后再试或手动录入");
        }
    }

    private String search(Map<String, Object> args, List<Map<String, Object>> steps) throws Exception {
        String keyword = str(args.get("keyword")).trim();
        if (keyword.isBlank()) {
            throw new IllegalArgumentException("请告诉我片名");
        }
        List<Map<String, Object>> candidates = douban.suggest(keyword);
        addStep(steps, "search_movie_online", args,
                candidates.isEmpty() ? "豆瓣没有搜到《" + keyword + "》"
                        : "在豆瓣找到 " + candidates.size() + " 个候选", null);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", candidates.size());
        data.put("candidates", candidates);
        if (candidates.isEmpty()) {
            data.put("message", "没有搜到，请确认片名，或改用「电影录入」手动添加");
        } else if (candidates.size() > 1) {
            data.put("message", "候选超过 1 部，先看是否有片名完全一致的一项；没有完全一致时再让管理员确认");
        }
        return json(data);
    }

    private String detail(Map<String, Object> args, List<Map<String, Object>> steps, Context ctx)
            throws Exception {
        String subjectId = str(args.get("subjectId")).trim();
        if (!subjectId.matches("\\d+")) {
            throw new IllegalArgumentException("豆瓣条目编号不正确");
        }
        Map<String, Object> detail = detailOf(subjectId, ctx);
        addStep(steps, "get_movie_detail", args, "读取《" + str(detail.get("title")) + "》资料", null);
        return json(detail);
    }

    private String createDraft(Map<String, Object> args, List<Map<String, Object>> steps, Context ctx)
            throws Exception {
        String subjectId = str(args.get("subjectId")).trim();
        if (!subjectId.matches("\\d+")) {
            throw new IllegalArgumentException("缺少豆瓣条目编号");
        }
        Map<String, Object> detail = detailOf(subjectId, ctx);
        ScheduleSpec spec = resolveSpec(args, detail);

        Long duplicate = movieMapper.selectCount(Wrappers.<Movie>lambdaQuery()
                .eq(Movie::getTitle, spec.title())
                .ge(Movie::getRunEnd, LocalDate.now()));
        if (duplicate != null && duplicate > 0) {
            addStep(steps, "create_movie_draft", args, "《" + spec.title() + "》已在片库", null);
            return error("片库里已有《" + spec.title() + "》，请直接在「场次管理」里加场，避免重复上架");
        }

        AdminMoviePlanService.Plan plan = planService.plan(spec.runStart(), spec.runEnd(),
                spec.duration(), spec.halls(), spec.showsPerDay(), spec.price(), spec.replaceOld());
        if (plan.slots().isEmpty()) {
            addStep(steps, "create_movie_draft", args, "没有可用时段", null);
            return error("所选影厅在档期内没有空闲时段，请换影厅或调整开画日");
        }

        List<String> warnings = new ArrayList<>();
        String posterPath = savePoster(detail, subjectId, warnings);
        AdminMovieDraftStore.Draft draft = buildDraft(ctx, subjectId, spec, detail, plan, posterPath);
        startTrailer(args, detail, draft, warnings);
        if (plan.missedDays() > 0) {
            warnings.add("有 " + plan.missedDays() + " 天没有排到空闲时段");
        }

        draftStore.create(draft);
        Map<String, Object> view = draftStore.view(draft, 8);
        view.put("doubanUrl", detail.get("doubanUrl"));
        view.put("warnings", warnings);
        view.put("trailerStatus", draft.getTrailerJobId() == null ? "NONE" : "RUNNING");
        ctx.lastDraftView = view;

        addStep(steps, "create_movie_draft", args,
                "已生成《" + spec.title() + "》草案：" + plan.slots().size() + " 场，待确认", view);
        return json(Map.of("draft", view));
    }

    /** 把参数和豆瓣资料合并成一份可校验的排片规格 */
    private ScheduleSpec resolveSpec(Map<String, Object> args, Map<String, Object> detail) {
        String title = firstNonBlank(str(args.get("title")), str(detail.get("title")));
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("豆瓣没有返回片名，请手动补充");
        }
        LocalDate releaseDate = parseDate(args.get("releaseDate"));
        if (releaseDate == null) {
            releaseDate = parseDate(str(detail.get("releaseDate")));
        }
        if (releaseDate == null) {
            throw new IllegalArgumentException("请告诉我上映日期，例如 2027-02-06");
        }

        LocalDate today = LocalDate.now();
        LocalDate runStart = parseDate(args.get("runStart"));
        if (runStart == null || runStart.isBefore(today)) {
            runStart = releaseDate.isBefore(today) ? today : releaseDate;
        }
        LocalDate runEnd = parseDate(args.get("runEnd"));
        if (runEnd == null) {
            // 默认排到 2027-06-30；若影片在那之后才上，至少给 120 天档期
            runEnd = DEFAULT_RUN_END.isAfter(runStart.plusDays(119))
                    ? DEFAULT_RUN_END : runStart.plusDays(120);
        }
        if (runEnd.isBefore(runStart)) {
            runEnd = runStart.plusDays(120);
        }

        int duration = intArg(args.get("duration"));
        if (duration < 40) {
            duration = intValue(detail.get("duration")) > 0 ? intValue(detail.get("duration")) : 120;
        }
        BigDecimal price = decimalArg(args.get("price"));
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            price = new BigDecimal("45.00");
        }
        List<String> halls = arrayArg(args.get("halls"));
        if (halls.isEmpty()) {
            halls = List.of("1号厅", "IMAX厅");
        }
        int showsPerDay = intArg(args.get("showsPerDay"));
        if (showsPerDay <= 0) {
            showsPerDay = 2;
        }
        boolean replaceOld = !Boolean.FALSE.equals(args.get("replaceOld"));
        return new ScheduleSpec(title, releaseDate, runStart, runEnd, duration,
                price, halls, showsPerDay, replaceOld);
    }

    private AdminMovieDraftStore.Draft buildDraft(Context ctx, String subjectId, ScheduleSpec spec,
                                                  Map<String, Object> detail,
                                                  AdminMoviePlanService.Plan plan, String posterPath) {
        AdminMovieDraftStore.Draft draft = new AdminMovieDraftStore.Draft();
        draft.setAdminId(ctx.adminId);
        draft.setSubjectId(subjectId);
        draft.setTitle(spec.title());
        draft.setDirector(str(detail.get("directors")));
        draft.setCast(str(detail.get("actors")));
        draft.setGenre(str(detail.get("genres")));
        draft.setDescription(str(detail.get("intro")));
        draft.setDuration(spec.duration());
        draft.setPrice(spec.price());
        draft.setReleaseDate(spec.releaseDate());
        draft.setRunStart(spec.runStart());
        draft.setRunEnd(spec.runEnd());
        draft.setHalls(spec.halls());
        draft.setShowsPerDay(spec.showsPerDay());
        draft.setPosterPath(posterPath);
        draft.setSlots(plan.slots());
        draft.setReplacements(plan.replacements());
        draft.setTotalDays(plan.totalDays());
        draft.setMissedDays(plan.missedDays());
        return draft;
    }

    private String savePoster(Map<String, Object> detail, String subjectId, List<String> warnings) {
        String posterUrl = str(detail.get("posterUrl"));
        if (posterUrl.isBlank()) {
            warnings.add("豆瓣没有海报");
            return null;
        }
        try {
            byte[] image = douban.download(posterUrl, 12L * 1024 * 1024);
            return assetService.savePoster(image, subjectId);
        } catch (Exception e) {
            warnings.add("海报下载失败，已用兜底图");
            log.warn("[AI上片] 海报下载失败：{}", e.getMessage());
            return null;
        }
    }

    private void startTrailer(Map<String, Object> args, Map<String, Object> detail,
                              AdminMovieDraftStore.Draft draft, List<String> warnings) {
        if (Boolean.FALSE.equals(args.get("withTrailer"))) {
            return;
        }
        String videoUrl = firstTrailer(detail);
        if (videoUrl.isBlank()) {
            warnings.add("豆瓣没有可下载的预告片");
            return;
        }
        draft.setTrailerJobId(trailerJobs.start(draft, videoUrl));
    }

    private Map<String, Object> detailOf(String subjectId, Context ctx) throws Exception {
        Map<String, Object> detail = ctx.details.get(subjectId);
        if (detail == null) {
            detail = douban.detail(subjectId);
            ctx.details.put(subjectId, detail);
        }
        return detail;
    }

    private void addStep(List<Map<String, Object>> steps, String name, Map<String, Object> args,
                         String summary, Map<String, Object> draft) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", name);
        step.put("args", args);
        step.put("summary", summary);
        if (draft != null) {
            step.put("draft", draft);
        }
        steps.add(step);
    }

    private Map<String, Object> parseArgs(String json) {
        try {
            if (json == null || json.isBlank()) {
                return new LinkedHashMap<>();
            }
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private String error(String message) {
        try {
            return objectMapper.writeValueAsString(Map.of("error", message));
        } catch (Exception e) {
            return "{\"error\":\"工具执行失败\"}";
        }
    }

    private static String firstTrailer(Map<String, Object> detail) {
        Object value = detail.get("trailers");
        if (!(value instanceof List<?> list) || list.isEmpty()) {
            return "";
        }
        Object first = list.get(0);
        if (first instanceof Map<?, ?> map) {
            return str(map.get("videoUrl"));
        }
        return "";
    }

    private static LocalDate parseDate(Object value) {
        String text = str(value).trim();
        if (text.isBlank()) {
            return null;
        }
        Matcher matcher = CN_DATE.matcher(text);
        if (matcher.find()) {
            try {
                return LocalDate.of(Integer.parseInt(matcher.group(1)),
                        Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
            } catch (Exception ignored) {
                return null;
            }
        }
        try {
            return LocalDate.parse(text.substring(0, Math.min(10, text.length())), DATE);
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> arrayArg(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                String text = str(item).trim();
                if (!text.isBlank()) {
                    result.add(text);
                }
            }
        } else if (value != null) {
            for (String item : str(value).split("[,，、/]")) {
                if (!item.trim().isBlank()) {
                    result.add(item.trim());
                }
            }
        }
        return result;
    }

    private static int intArg(Object value) {
        try {
            return value == null ? 0 : Integer.parseInt(str(value).replace(".0", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private static int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return intArg(value);
    }

    private static BigDecimal decimalArg(Object value) {
        try {
            return value == null ? null : new BigDecimal(str(value));
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String firstNonBlank(String a, String b) {
        return a == null || a.isBlank() ? b : a;
    }

    private static String brief(String message) {
        return message.length() > 100 ? message.substring(0, 100) : message;
    }
}
