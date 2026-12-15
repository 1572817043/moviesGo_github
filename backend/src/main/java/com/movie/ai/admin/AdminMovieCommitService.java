package com.movie.ai.admin;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 上片的确认落库：影片 + 场次在同一个事务里写入。
 *
 * <p>预演过的场次在提交时会重新校验一次占用；如果所选影厅已被排满，
 * 整笔回滚并提示管理员重新生成草案，不留下半部影片或半套场次。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMovieCommitService {

    private final AdminMovieDraftStore draftStore;
    private final MovieMapper movieMapper;
    private final AdminMoviePlanService planService;
    private final AdminAssetService assetService;

    @Transactional
    public Map<String, Object> commit(String token, Integer adminId, BigDecimal priceOverride) {
        AdminMovieDraftStore.Draft draft = draftStore.get(token, adminId);
        if (draft == null) {
            throw new IllegalArgumentException("草案不存在或已过期，请让 AI 重新生成");
        }
        AdminMovieDraftStore.Committed done = draftStore.getCommitted(token);
        if (done != null) {
            return result(done.movieId(), done.title(), done.screeningCount(),
                    draft.getPosterPath(), draft.getTrailerPath());
        }

        Long duplicate = movieMapper.selectCount(Wrappers.<Movie>lambdaQuery()
                .eq(Movie::getTitle, draft.getTitle())
                .ge(Movie::getRunEnd, LocalDate.now()));
        if (duplicate != null && duplicate > 0) {
            cleanupAssets(draft);
            throw new IllegalArgumentException("片库里已有《" + draft.getTitle()
                    + "》，请直接在「场次管理」里加场，避免重复上架");
        }

        BigDecimal price = priceOverride != null && priceOverride.compareTo(BigDecimal.ZERO) > 0
                ? priceOverride : draft.getPrice();
        List<AdminMoviePlanService.Slot> slots = draft.getSlots();
        if (priceOverride != null && priceOverride.compareTo(BigDecimal.ZERO) > 0) {
            slots = repriced(draft.getSlots(), price);
        }

        Movie movie = new Movie();
        movie.setTitle(truncate(draft.getTitle(), 100));
        movie.setDirector(truncate(draft.getDirector(), 50));
        movie.setCast(truncate(draft.getCast(), 500));
        movie.setGenre(truncate(draft.getGenre(), 100));
        movie.setDescription(draft.getDescription());
        movie.setDuration(draft.getDuration());
        movie.setPrice(price);
        movie.setStock(0);
        movie.setPosterPath(draft.getPosterPath());
        movie.setTrailerPath(draft.getTrailerPath());
        movie.setReleaseDate(draft.getReleaseDate());
        movie.setRunStart(draft.getRunStart());
        movie.setRunEnd(draft.getRunEnd());
        movie.setCreateTime(LocalDateTime.now());
        movie.setUpdateTime(LocalDateTime.now());
        movieMapper.insert(movie);

        int removed = planService.deleteReplacements(draft.getReplacements());
        List<AdminMoviePlanService.Slot> free = planService.filterFree(slots);
        if (free.isEmpty()) {
            cleanupAssets(draft);
            throw new IllegalStateException("预演时段已经被其它场次或订单占用，请让 AI 重新生成草案");
        }
        log.info("[AI上片] 替换旧场次 {} 条，保留新场次 {} 条", removed, free.size());
        int inserted;
        try {
            inserted = planService.insertSlots(movie.getId(), free);
        } catch (RuntimeException e) {
            cleanupAssets(draft);
            throw e;
        }
        if (inserted == 0) {
            cleanupAssets(draft);
            throw new IllegalStateException("没有写入任何场次，请重新生成草案");
        }

        draftStore.markCommitted(token, movie.getId(), movie.getTitle(), inserted);
        draft.setPosterPath(movie.getPosterPath());
        draft.setTrailerPath(movie.getTrailerPath());
        log.info("[AI上片] 《{}》上架成功，影片 {}，场次 {} 条", movie.getTitle(), movie.getId(), inserted);
        return result(movie.getId(), movie.getTitle(), inserted, movie.getPosterPath(), movie.getTrailerPath());
    }

    private List<AdminMoviePlanService.Slot> repriced(List<AdminMoviePlanService.Slot> slots,
                                                      BigDecimal price) {
        List<AdminMoviePlanService.Slot> result = new ArrayList<>();
        for (AdminMoviePlanService.Slot slot : slots) {
            result.add(new AdminMoviePlanService.Slot(slot.date(), slot.hall(), slot.start(), slot.end(),
                    price, slot.seats(), slot.replaceScreeningId()));
        }
        return result;
    }

    private void cleanupAssets(AdminMovieDraftStore.Draft draft) {
        assetService.deleteQuietly(draft.getPosterPath(), false);
        // 预告片任务可能仍在下载，任务完成时会再写一次；这里只清理已经落地的文件
        if (draft.getTrailerPath() != null) {
            assetService.deleteQuietly(draft.getTrailerPath(), true);
        }
    }

    private Map<String, Object> result(Integer movieId, String title, int count,
                                       String posterPath, String trailerPath) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("movieId", movieId);
        data.put("title", title);
        data.put("screeningCount", count);
        data.put("posterPath", posterPath);
        data.put("trailerPath", trailerPath);
        return data;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
