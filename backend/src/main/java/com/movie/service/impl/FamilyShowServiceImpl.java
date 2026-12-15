package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Movie;
import com.movie.entity.Screening;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.ScreeningMapper;
import com.movie.service.FamilyShowService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 亲子场规则（不落库，按影片类型 + 日间时段实时判定）：
 * 动画/家庭/儿童类型，且开场时间在 09:00–20:00（含早场与晚场）。
 */
@Service
@RequiredArgsConstructor
public class FamilyShowServiceImpl implements FamilyShowService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final LocalTime DAY_START = LocalTime.of(9, 0);
    private static final LocalTime DAY_END = LocalTime.of(20, 0);
    private static final Set<String> FAMILY_GENRES = Set.of("动画", "家庭", "儿童", "亲子");

    private final MovieMapper movieMapper;
    private final ScreeningMapper screeningMapper;

    @Override
    public List<Map<String, Object>> listings(int days) {
        int span = Math.max(1, Math.min(days, 14));
        LocalDateTime from = LocalDateTime.now();
        LocalDateTime to = LocalDate.now().plusDays(span).atTime(23, 59);

        List<Movie> movies = movieMapper.selectList(Wrappers.<Movie>lambdaQuery()
                .and(w -> w.like(Movie::getGenre, "动画")
                        .or().like(Movie::getGenre, "家庭")
                        .or().like(Movie::getGenre, "儿童")));
        if (movies.isEmpty()) {
            return List.of();
        }
        Map<Integer, Movie> movieMap = movies.stream()
                .collect(Collectors.toMap(Movie::getId, m -> m, (a, b) -> a));

        List<Screening> screenings = screeningMapper.selectList(Wrappers.<Screening>lambdaQuery()
                .in(Screening::getMovieId, movieMap.keySet())
                .ge(Screening::getStartTime, from)
                .le(Screening::getStartTime, to)
                .gt(Screening::getRemainingSeats, 0)
                .orderByAsc(Screening::getStartTime)
                .last("limit 400"));

        Map<Integer, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (Screening s : screenings) {
            Movie movie = movieMap.get(s.getMovieId());
            if (movie == null || !isFamilyTime(s.getStartTime())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("screeningId", s.getId());
            item.put("date", s.getStartTime().toLocalDate().toString());
            item.put("weekday", weekday(s.getStartTime().toLocalDate()));
            item.put("time", s.getStartTime().format(TIME_FMT));
            item.put("hall", s.getHallNumber());
            item.put("price", s.getPrice());
            item.put("childPrice", childPrice(s.getPrice()));
            item.put("remaining", s.getRemainingSeats());
            grouped.computeIfAbsent(movie.getId(), k -> new ArrayList<>()).add(item);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<Integer, List<Map<String, Object>>> entry : grouped.entrySet()) {
            Movie movie = movieMap.get(entry.getKey());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("movieId", movie.getId());
            item.put("title", movie.getTitle());
            item.put("genre", movie.getGenre());
            item.put("duration", movie.getDuration());
            item.put("poster", movie.getPosterPath());
            item.put("screenings", entry.getValue());
            result.add(item);
        }
        return result;
    }

    @Override
    public boolean isFamilyShow(Integer screeningId) {
        if (screeningId == null) {
            return false;
        }
        Screening screening = screeningMapper.selectById(screeningId);
        if (screening == null || !isFamilyTime(screening.getStartTime())) {
            return false;
        }
        Movie movie = movieMapper.selectById(screening.getMovieId());
        return movie != null && isFamilyGenre(movie.getGenre());
    }

    @Override
    public BigDecimal childPrice(BigDecimal adultPrice) {
        if (adultPrice == null) {
            return BigDecimal.ZERO;
        }
        return adultPrice.multiply(new BigDecimal("0.5")).setScale(2, RoundingMode.HALF_UP);
    }

    private boolean isFamilyTime(LocalDateTime time) {
        if (time == null) {
            return false;
        }
        LocalTime t = time.toLocalTime();
        return !t.isBefore(DAY_START) && !t.isAfter(DAY_END);
    }

    private boolean isFamilyGenre(String genre) {
        if (genre == null) {
            return false;
        }
        for (String g : genre.split(",")) {
            if (FAMILY_GENRES.contains(g.trim())) {
                return true;
            }
        }
        return false;
    }

    private String weekday(LocalDate date) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[date.getDayOfWeek().getValue() - 1];
    }
}
