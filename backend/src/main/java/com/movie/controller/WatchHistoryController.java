package com.movie.controller;

import com.movie.common.Result;
import com.movie.dto.WatchRecordVO;
import com.movie.entity.User;
import com.movie.service.WatchHistoryService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 观影记录接口：只做参数接收、登录校验与结果封装。
 */
@RestController
@RequestMapping("/api/watch-history")
@RequiredArgsConstructor
public class WatchHistoryController {

    private final WatchHistoryService watchHistoryService;

    @GetMapping("/my")
    public Result<Map<String, Object>> my(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "12") int size,
                                          @RequestParam(required = false) String genre,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(defaultValue = "time") String sort,
                                          HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(watchHistoryService.listMy(user.getId(), page, size, genre, keyword, sort));
    }

    @GetMapping("/stats")
    public Result<Map<String, Object>> stats(HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(watchHistoryService.stats(user.getId()));
    }

    @GetMapping("/check/{movieId}")
    public Result<WatchRecordVO> check(@PathVariable Integer movieId, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.success(null);
        }
        return Result.success(watchHistoryService.check(user.getId(), movieId));
    }

    @PostMapping
    public Result<WatchRecordVO> mark(@RequestBody Map<String, Object> body, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        Integer movieId = body.get("movieId") == null ? null : Integer.valueOf(body.get("movieId").toString());
        if (movieId == null) {
            return Result.error(400, "电影不存在");
        }
        try {
            watchHistoryService.mark(user.getId(), movieId, asInt(body.get("rating")), asInt(body.get("favorite")));
            return Result.success("已记录", null);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Integer id, @RequestBody Map<String, Object> body, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            watchHistoryService.update(user.getId(), id, asInt(body.get("rating")), asInt(body.get("favorite")));
            return Result.success("已更新", null);
        } catch (SecurityException e) {
            return Result.error(403, e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            watchHistoryService.delete(user.getId(), id);
            return Result.success("已删除", null);
        } catch (SecurityException e) {
            return Result.error(403, e.getMessage());
        }
    }

    private User current(HttpSession session) {
        return (User) session.getAttribute("user");
    }

    private Integer asInt(Object value) {
        return value == null ? null : Integer.valueOf(value.toString());
    }
}
