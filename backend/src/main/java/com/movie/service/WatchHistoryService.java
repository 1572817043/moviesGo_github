package com.movie.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.movie.dto.WatchRecordVO;
import com.movie.entity.Movie;
import com.movie.entity.WatchHistory;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.WatchHistoryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 观影记录业务：查询、统计、标记、修改、删除。
 * Controller 只做参数校验与响应封装，业务与数据访问都在这里。
 */
@Service
@RequiredArgsConstructor
public class WatchHistoryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final WatchHistoryMapper watchHistoryMapper;
    private final MovieMapper movieMapper;
    private final RecommendService recommendService;

    public Map<String, Object> listMy(int userId, int page, int size, String genre, String keyword, String sort) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        List<WatchHistory> rows = watchHistoryMapper.selectList(
                new QueryWrapper<WatchHistory>().eq("user_id", userId));
        Map<Integer, Movie> movies = movieMap();

        List<WatchRecordVO> list = new ArrayList<>();
        for (WatchHistory h : rows) {
            Movie m = movies.get(h.getMovieId());
            if (m == null) {
                continue;
            }
            if (genre != null && !genre.isBlank() && (m.getGenre() == null || !m.getGenre().contains(genre))) {
                continue;
            }
            if (keyword != null && !keyword.isBlank() && !m.getTitle().contains(keyword)) {
                continue;
            }
            list.add(toVO(h, m));
        }
        sortList(list, sort);

        int total = list.size();
        int from = Math.max(0, (safePage - 1) * safeSize);
        int to = Math.min(total, from + safeSize);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", from >= total ? List.of() : list.subList(from, to));
        data.put("total", total);
        data.put("pages", (total + safeSize - 1) / safeSize);
        data.put("current", safePage);
        data.put("size", safeSize);
        return data;
    }

    public Map<String, Object> stats(int userId) {
        List<WatchHistory> all = watchHistoryMapper.selectList(
                new QueryWrapper<WatchHistory>().eq("user_id", userId));
        Map<Integer, Movie> movies = movieMap();

        Map<String, Integer> genreCount = new HashMap<>();
        int rated = 0, favorite = 0, sum = 0, highRated = 0, thisMonth = 0;
        LocalDateTime monthAgo = LocalDateTime.now().minusDays(30);

        for (WatchHistory h : all) {
            Movie m = movies.get(h.getMovieId());
            if (m != null && m.getGenre() != null) {
                for (String g : m.getGenre().split(",")) {
                    if (!g.isBlank()) {
                        genreCount.merge(g.trim(), 1, Integer::sum);
                    }
                }
            }
            if (h.getRating() != null) {
                rated++;
                sum += h.getRating();
                if (h.getRating() >= 4) {
                    highRated++;
                }
            }
            if (h.getFavorite() != null && h.getFavorite() == 1) {
                favorite++;
            }
            if (h.getWatchedAt() != null && h.getWatchedAt().isAfter(monthAgo)) {
                thisMonth++;
            }
        }

        List<Map<String, Object>> topGenres = genreCount.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(4)
                .map(e -> {
                    Map<String, Object> g = new LinkedHashMap<>();
                    g.put("name", e.getKey());
                    g.put("count", e.getValue());
                    g.put("pct", all.isEmpty() ? 0 : Math.round(e.getValue() * 100.0 / all.size()));
                    return g;
                }).toList();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", all.size());
        data.put("ratedCount", rated);
        data.put("favoriteCount", favorite);
        data.put("avgRating", rated == 0 ? 0 : Math.round(sum * 10.0 / rated) / 10.0);
        data.put("thisMonth", thisMonth);
        data.put("highRated", highRated);
        data.put("topGenres", topGenres);
        return data;
    }

    public WatchRecordVO check(int userId, int movieId) {
        WatchHistory h = findByUserAndMovie(userId, movieId);
        if (h == null) {
            return null;
        }
        Movie m = movieMapper.selectById(movieId);
        return toVO(h, m);
    }

    public void mark(int userId, int movieId, Integer rating, Integer favorite) {
        if (movieMapper.selectById(movieId) == null) {
            throw new IllegalArgumentException("电影不存在");
        }
        validateRating(rating);
        WatchHistory exist = findByUserAndMovie(userId, movieId);
        if (exist != null) {
            exist.setRating(rating);
            exist.setFavorite(favorite == null ? 0 : favorite);
            watchHistoryMapper.updateById(exist);
        } else {
            WatchHistory h = new WatchHistory();
            h.setUserId(userId);
            h.setMovieId(movieId);
            h.setRating(rating);
            h.setFavorite(favorite == null ? 0 : favorite);
            h.setWatchedAt(LocalDateTime.now());
            h.setSource("online");
            watchHistoryMapper.insert(h);
        }
        recommendService.invalidate();
    }

    public void update(int userId, int id, Integer rating, Integer favorite) {
        WatchHistory h = watchHistoryMapper.selectById(id);
        if (h == null || !Objects.equals(h.getUserId(), userId)) {
            throw new SecurityException("无权操作该记录");
        }
        if (rating != null) {
            validateRating(rating);
            h.setRating(rating);
        }
        if (favorite != null) {
            h.setFavorite(favorite);
        }
        watchHistoryMapper.updateById(h);
        recommendService.invalidate();
    }

    public void delete(int userId, int id) {
        WatchHistory h = watchHistoryMapper.selectById(id);
        if (h == null || !Objects.equals(h.getUserId(), userId)) {
            throw new SecurityException("无权操作该记录");
        }
        watchHistoryMapper.deleteById(id);
        recommendService.invalidate();
    }

    private void validateRating(Integer rating) {
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new IllegalArgumentException("评分需在 1-5 之间");
        }
    }

    private WatchHistory findByUserAndMovie(int userId, int movieId) {
        return watchHistoryMapper.selectOne(new QueryWrapper<WatchHistory>()
                .eq("user_id", userId).eq("movie_id", movieId).last("limit 1"));
    }

    private void sortList(List<WatchRecordVO> list, String sort) {
        if ("rating".equals(sort)) {
            list.sort(Comparator.comparing((WatchRecordVO v) -> v.getRating() == null ? 0 : v.getRating()).reversed());
        } else {
            list.sort(Comparator.comparing(WatchRecordVO::getWatchedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())));
        }
    }

    private WatchRecordVO toVO(WatchHistory h, Movie m) {
        WatchRecordVO vo = new WatchRecordVO();
        vo.setId(h.getId());
        vo.setMovieId(h.getMovieId());
        vo.setRating(h.getRating());
        vo.setFavorite(h.getFavorite());
        vo.setWatchedAt(h.getWatchedAt());
        vo.setSource(h.getSource());
        if (m != null) {
            vo.setTitle(m.getTitle());
            vo.setGenre(m.getGenre());
            vo.setPosterPath(m.getPosterPath());
        }
        return vo;
    }

    private Map<Integer, Movie> movieMap() {
        Map<Integer, Movie> map = new HashMap<>();
        for (Movie m : movieMapper.selectList(null)) {
            map.put(m.getId(), m);
        }
        return map;
    }
}
