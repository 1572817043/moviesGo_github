package com.movie.util;

import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 影院档期规划器。
 *
 * <p>以启动当天为锚点，为「当前档期」的若干部影片排出连续开画计划：
 * 每部片运行 {@link #RUN_DAYS} 天，相邻两部开画日相隔 {@link #STAGGER_DAYS} 天。
 * 这样任意一天都有若干部在映影片，最后一部一直排到锚点 + 约 220 天，
 * 覆盖答辩周期（当前约到 2027 年 6 月底）。</p>
 *
 * <p>其余影片一律视为已下映：档期取原始上映日 + {@link #HISTORY_RUN_DAYS} 天，
 * 只保留资料与影评，不再生成场次。</p>
 */
@Component
@RequiredArgsConstructor
public class RunWindowPlanner {

    /** 取片库中上映日期最新的若干部作为当前档期 */
    private static final int FEATURE_COUNT = 24;
    /** 当前档期每部片的放映天数 */
    private static final int RUN_DAYS = 120;
    /** 相邻两部片开画间隔 */
    private static final int STAGGER_DAYS = 8;
    /** 已下映影片按原始上映日推算的历史档期长度 */
    private static final int HISTORY_RUN_DAYS = 42;
    /** 有订单的影片最多额外纳入多少部，避免历史订单对应的场次「影片已下映」 */
    private static final int ORDER_MOVIE_LIMIT = 12;
    /**
     * 固定纳入当前档期的演示影片（经典复映）。
     * 这些片名出现在演示脚本、录屏与论文截图里，必须保证开箱有场次。
     */
    private static final List<String> DEMO_TITLES = List.of("流浪地球2");

    private final MovieMapper movieMapper;
    private final JdbcTemplate jdbcTemplate;

    /**
     * 重新锚定全部影片档期。
     *
     * @return 规划后的影片列表（已带上最新档期字段）
     */
    public List<Movie> assign(LocalDate today) {
        List<Movie> movies = movieMapper.selectList(null);
        if (movies.isEmpty()) {
            return movies;
        }

        // 1. 当前档期：上映日期最新的若干部 + 有订单的影片（保证历史订单不断链）
        List<Movie> byRelease = new ArrayList<>(movies);
        byRelease.sort(Comparator
                .comparing(Movie::getReleaseDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Movie::getId, Comparator.reverseOrder()));

        Set<Integer> featureIds = new LinkedHashSet<>();
        for (Movie movie : byRelease) {
            if (featureIds.size() >= FEATURE_COUNT) {
                break;
            }
            featureIds.add(movie.getId());
        }
        for (Integer id : orderMovieIds()) {
            if (featureIds.size() >= FEATURE_COUNT + ORDER_MOVIE_LIMIT) {
                break;
            }
            featureIds.add(id);
        }

        // 2. 当前档期按顺序滚动开画
        Set<Integer> orderIds = new HashSet<>(orderMovieIds());
        // 演示影片排在最前，保证锚点当天就在映
        for (Movie movie : movies) {
            if (DEMO_TITLES.contains(movie.getTitle())) {
                featureIds.add(movie.getId());
            }
        }
        List<Movie> features = new ArrayList<>();
        for (Movie movie : byRelease) {
            if (featureIds.contains(movie.getId())) {
                features.add(movie);
            }
        }
        // 有订单的影片优先排在前面，保证历史订单的场次落在它的档期内
        features.sort(Comparator
                .comparing((Movie m) -> DEMO_TITLES.contains(m.getTitle()) ? 0 : (orderIds.contains(m.getId()) ? 1 : 2))
                .thenComparing(Movie::getReleaseDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Movie::getId, Comparator.reverseOrder()));

        LocalDate firstStart = today.minusDays(80);
        List<Object[]> batch = new ArrayList<>();
        Set<Integer> planned = new HashSet<>();
        for (int i = 0; i < features.size(); i++) {
            Movie movie = features.get(i);
            // 真实新片按实际上映日开画，不参与滚动错峰（否则会被排到未来）
            boolean fresh = movie.getReleaseDate() != null
                    && !movie.getReleaseDate().isBefore(today.minusDays(45));
            LocalDate start = fresh ? movie.getReleaseDate() : firstStart.plusDays((long) i * STAGGER_DAYS);
            // 新片档期统一延到答辩窗口结束（2027-06-30），保证每天都有排片
            LocalDate end = fresh ? LocalDate.of(2027, 6, 30) : start.plusDays(RUN_DAYS);
            batch.add(new Object[]{start, end, movie.getId()});
            movie.setRunStart(start);
            movie.setRunEnd(end);
            planned.add(movie.getId());
        }

        // 3. 其余影片：按原始上映日推算历史档期，已下映
        for (Movie movie : movies) {
            if (planned.contains(movie.getId())) {
                continue;
            }
            LocalDate start = movie.getReleaseDate() != null ? movie.getReleaseDate() : today.minusDays(500);
            LocalDate end = start.plusDays(HISTORY_RUN_DAYS);
            batch.add(new Object[]{start, end, movie.getId()});
            movie.setRunStart(start);
            movie.setRunEnd(end);
        }

        if (!batch.isEmpty()) {
            jdbcTemplate.batchUpdate("UPDATE movies SET run_start = ?, run_end = ? WHERE id = ?", batch);
        }

        long showing = movies.stream().filter(m -> MovieRunStatus.bookable(m, today)).count();
        long upcoming = movies.stream().filter(m -> MovieRunStatus.UPCOMING.equals(MovieRunStatus.of(m, today))).count();
        System.out.println("[RunWindow] 档期锚点 " + today + "：在映 " + showing
                + " 部、待映 " + upcoming + " 部、已下映 " + (movies.size() - showing - upcoming) + " 部");
        return movies;
    }

    private List<Integer> orderMovieIds() {
        try {
            return jdbcTemplate.queryForList(
                    "SELECT DISTINCT s.movie_id FROM orders o "
                            + "JOIN screenings s ON s.id = o.screening_id "
                            + "WHERE s.movie_id IS NOT NULL ORDER BY s.movie_id DESC LIMIT " + ORDER_MOVIE_LIMIT,
                    Integer.class);
        } catch (Exception e) {
            System.out.println("[RunWindow] 读取订单影片失败：" + e.getMessage());
            return List.of();
        }
    }
}
