package com.movie.ai.admin;

import lombok.Data;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 上片草案的短期存储。
 *
 * <p>草案里有海报/预告片文件名和整段排期，不适合塞进模型上下文，
 * 因此只把 token 交给前端；确认时凭 token 取回。token 绑定管理员、
 * 20 分钟过期、一次性提交，重复点击返回同一结果。</p>
 */
@Component
public class AdminMovieDraftStore {

    private static final long TTL_MS = 20 * 60 * 1000L;
    private static final long COMMITTED_TTL_MS = 10 * 60 * 1000L;

    private final Map<String, Draft> drafts = new ConcurrentHashMap<>();
    private final Map<String, Committed> committed = new ConcurrentHashMap<>();

    @Data
    public static class Draft {
        private String token;
        private Integer adminId;
        private long expireAt;
        private String subjectId;
        private String title;
        private String director;
        private String cast;
        private String genre;
        private String description;
        private Integer duration;
        private BigDecimal price;
        private LocalDate releaseDate;
        private LocalDate runStart;
        private LocalDate runEnd;
        private List<String> halls = new ArrayList<>();
        private Integer showsPerDay;
        private String posterPath;
        private String trailerPath;
        private String trailerJobId;
        private List<AdminMoviePlanService.Slot> slots = new ArrayList<>();
        private List<AdminMoviePlanService.Replacement> replacements = new ArrayList<>();
        private int totalDays;
        private int missedDays;
        private Integer committedMovieId;
        private Integer committedCount;
    }

    public record Committed(Integer movieId, String title, Integer screeningCount, long at) {
    }

    public Draft create(Draft draft) {
        cleanup();
        draft.setToken(UUID.randomUUID().toString().replace("-", ""));
        draft.setExpireAt(System.currentTimeMillis() + TTL_MS);
        drafts.put(draft.getToken(), draft);
        return draft;
    }

    public Draft get(String token, Integer adminId) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Draft draft = drafts.get(token);
        if (draft == null) {
            return null;
        }
        if (draft.getExpireAt() < System.currentTimeMillis()) {
            drafts.remove(token);
            return null;
        }
        if (adminId != null && !adminId.equals(draft.getAdminId())) {
            return null;
        }
        return draft;
    }

    public Committed getCommitted(String token) {
        Committed result = committed.get(token);
        if (result == null) {
            return null;
        }
        if (result.at() + COMMITTED_TTL_MS < System.currentTimeMillis()) {
            committed.remove(token);
            return null;
        }
        return result;
    }

    public void markCommitted(String token, Integer movieId, String title, int screeningCount) {
        committed.put(token, new Committed(movieId, title, screeningCount, System.currentTimeMillis()));
        Draft draft = drafts.get(token);
        if (draft != null) {
            draft.setCommittedMovieId(movieId);
            draft.setCommittedCount(screeningCount);
        }
    }

    /** 给前端的预览视图：不含视频直链，只给文件名与任务号 */
    public Map<String, Object> view(Draft draft, int sampleLimit) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("token", draft.getToken());
        view.put("title", draft.getTitle());
        view.put("director", draft.getDirector());
        view.put("cast", draft.getCast());
        view.put("genre", draft.getGenre());
        view.put("description", draft.getDescription());
        view.put("duration", draft.getDuration());
        view.put("price", draft.getPrice());
        view.put("releaseDate", draft.getReleaseDate() == null ? "" : draft.getReleaseDate().toString());
        view.put("runStart", draft.getRunStart() == null ? "" : draft.getRunStart().toString());
        view.put("runEnd", draft.getRunEnd() == null ? "" : draft.getRunEnd().toString());
        view.put("halls", draft.getHalls());
        view.put("showsPerDay", draft.getShowsPerDay());
        view.put("posterPath", draft.getPosterPath());
        view.put("trailerPath", draft.getTrailerPath());
        view.put("trailerJobId", draft.getTrailerJobId());
        view.put("screeningCount", draft.getSlots() == null ? 0 : draft.getSlots().size());
        view.put("totalDays", draft.getTotalDays());
        view.put("missedDays", draft.getMissedDays());
        int replaced = draft.getReplacements() == null ? 0 : draft.getReplacements().size();
        view.put("replacedCount", replaced);
        if (draft.getReplacements() != null && !draft.getReplacements().isEmpty()) {
            List<Map<String, Object>> samples = new ArrayList<>();
            for (AdminMoviePlanService.Replacement item : draft.getReplacements()) {
                if (samples.size() >= 5) {
                    break;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("movieTitle", item.movieTitle());
                row.put("hall", item.hall());
                row.put("start", item.start().toString().replace('T', ' ').substring(0, 16));
                samples.add(row);
            }
            view.put("replaceSamples", samples);
        }
        view.put("committed", draft.getCommittedMovieId() != null);
        view.put("movieId", draft.getCommittedMovieId());
        view.put("committedCount", draft.getCommittedCount());
        if (draft.getSlots() != null && !draft.getSlots().isEmpty()) {
            List<Map<String, Object>> samples = new ArrayList<>();
            for (AdminMoviePlanService.Slot slot : draft.getSlots()) {
                if (samples.size() >= sampleLimit) {
                    break;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", slot.date().toString());
                row.put("hall", slot.hall());
                row.put("start", slot.start().toString().replace('T', ' ').substring(0, 16));
                row.put("price", slot.price());
                row.put("seats", slot.seats());
                samples.add(row);
            }
            view.put("sampleSlots", samples);
        }
        return view;
    }

    private void cleanup() {
        if (drafts.size() < 40) {
            return;
        }
        long now = System.currentTimeMillis();
        drafts.entrySet().removeIf(entry -> entry.getValue().getExpireAt() < now);
        committed.entrySet().removeIf(entry -> entry.getValue().at() + COMMITTED_TTL_MS < now);
    }
}
