package com.movie.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import com.movie.util.MovieRunStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 海报资产视图：按片名/海报状态/档期状态筛选并分页，供管理端「海报管理」使用。
 * 与电影列表的区别是它只关心存量海报的巡检，不承担新增影片。
 */
@Service
@RequiredArgsConstructor
public class PosterAssetService {

    private final MovieMapper movieMapper;

    public Map<String, Object> page(int page, int size, String keyword,
                                    String posterStatus, String runStatus, String sort) {
        int current = Math.max(1, page);
        int pageSize = Math.min(96, Math.max(1, size));
        LocalDate today = LocalDate.now();

        LambdaQueryWrapper<Movie> query = Wrappers.lambdaQuery();
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            query.and(w -> w.like(Movie::getTitle, kw).or().like(Movie::getDirector, kw));
        }
        if ("missing".equals(posterStatus)) {
            query.and(w -> w.isNull(Movie::getPosterPath).or().eq(Movie::getPosterPath, ""));
        } else if ("exists".equals(posterStatus)) {
            query.isNotNull(Movie::getPosterPath).ne(Movie::getPosterPath, "");
        }

        if ("showing".equals(runStatus)) {
            query.le(Movie::getRunStart, today).ge(Movie::getRunEnd, today);
        } else if ("upcoming".equals(runStatus)) {
            query.gt(Movie::getRunStart, today);
        } else if ("offline".equals(runStatus)) {
            query.lt(Movie::getRunEnd, today);
        }

        if ("title".equals(sort)) {
            query.orderByAsc(Movie::getTitle);
        } else if ("release".equals(sort)) {
            query.orderByDesc(Movie::getReleaseDate);
        } else {
            query.orderByDesc(Movie::getUpdateTime);
        }

        Page<Movie> result = movieMapper.selectPage(new Page<>(current, pageSize), query);
        result.getRecords().forEach(movie -> movie.setRunStatus(MovieRunStatus.of(movie, today)));

        long all = movieMapper.selectCount(null);
        long missing = movieMapper.selectCount(Wrappers.<Movie>lambdaQuery()
                .and(w -> w.isNull(Movie::getPosterPath).or().eq(Movie::getPosterPath, "")));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", result.getRecords());
        data.put("total", result.getTotal());
        data.put("pages", result.getPages());
        data.put("current", result.getCurrent());
        data.put("size", result.getSize());
        data.put("all", all);
        data.put("missing", missing);
        return data;
    }
}
