package com.movie.util;

import com.movie.entity.Movie;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 影片档期状态派生。
 *
 * <p>档期（run_start ~ run_end）是本影院的排片窗口，不等同于影片原始上映日期：
 * 老片可以复映，新片可以延后开画。状态只由日期比较得出，不单独存字段，
 * 避免出现「状态字段与日期不一致」的脏数据。</p>
 */
public final class MovieRunStatus {

    /** 正在热映 */
    public static final String SHOWING = "SHOWING";
    /** 仍在映但 7 天内下线 */
    public static final String ENDING = "ENDING";
    /** 尚未开画 */
    public static final String UPCOMING = "UPCOMING";
    /** 已下映（无排期） */
    public static final String OFFLINE = "OFFLINE";

    private MovieRunStatus() {
    }

    public static String of(Movie movie, LocalDate today) {
        if (movie == null) {
            return OFFLINE;
        }
        LocalDate start = movie.getRunStart();
        LocalDate end = movie.getRunEnd();
        if (end != null && end.isBefore(today)) {
            return OFFLINE;
        }
        if (start != null && start.isAfter(today)) {
            return UPCOMING;
        }
        if (end != null && ChronoUnit.DAYS.between(today, end) <= 7) {
            return ENDING;
        }
        return SHOWING;
    }

    /** 是否还能买到票（热映/即将下映） */
    public static boolean bookable(Movie movie, LocalDate today) {
        String status = of(movie, today);
        return SHOWING.equals(status) || ENDING.equals(status);
    }
}
