package com.movie.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.movie.common.Result;
import com.movie.entity.Notification;
import com.movie.entity.User;
import com.movie.service.NotificationService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 站内通知：未读数、最近列表、全部已读 */
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public Result<Map<String, Object>> overview(HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(notificationService.overview(user.getId()));
    }

    /** 完整通知列表（下拉面板只有最近 20 条，消息中心用这个分页） */
    @GetMapping("/page")
    public Result<Map<String, Object>> page(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        Page<Notification> result = notificationService.lambdaQuery()
                .eq(Notification::getUserId, user.getId())
                .orderByDesc(Notification::getCreateTime)
                .page(new Page<>(Math.max(1, page), Math.min(50, Math.max(1, size))));
        long unread = notificationService.lambdaQuery()
                .eq(Notification::getUserId, user.getId())
                .eq(Notification::getReadFlag, 0)
                .count();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", result.getRecords());
        data.put("total", result.getTotal());
        data.put("current", result.getCurrent());
        data.put("size", result.getSize());
        data.put("unread", unread);
        return Result.success(data);
    }

    @PutMapping("/read-all")
    public Result<Map<String, Object>> readAll(HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        int n = notificationService.markAllRead(user.getId());
        return Result.success("已全部标为已读", Map.of("updated", n));
    }

    @PutMapping("/{id}/read")
    public Result<Void> readOne(@PathVariable Integer id, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        notificationService.lambdaUpdate()
                .eq(com.movie.entity.Notification::getId, id)
                .eq(com.movie.entity.Notification::getUserId, user.getId())
                .set(com.movie.entity.Notification::getReadFlag, 1)
                .update();
        return Result.success("已读", null);
    }

    private User current(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        return user instanceof User u ? u : null;
    }
}
