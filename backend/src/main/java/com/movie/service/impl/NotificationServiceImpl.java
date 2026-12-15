package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.movie.entity.Notification;
import com.movie.mapper.NotificationMapper;
import com.movie.service.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class NotificationServiceImpl extends ServiceImpl<NotificationMapper, Notification>
        implements NotificationService {

    @Override
    public void push(Integer userId, String type, String title, String content, String link) {
        if (userId == null || userId <= 0) {
            return;
        }
        try {
            Notification n = new Notification();
            n.setUserId(userId);
            n.setType(type);
            n.setTitle(title);
            n.setContent(content);
            n.setLink(link);
            n.setReadFlag(0);
            n.setCreateTime(LocalDateTime.now());
            save(n);
        } catch (Exception e) {
            // 通知只是体验增强，写失败不能影响支付/退票等主流程
            log.warn("通知写入失败 userId={} type={}: {}", userId, type, e.getMessage());
        }
    }

    @Override
    public Map<String, Object> overview(Integer userId) {
        Map<String, Object> data = new LinkedHashMap<>();
        long unread = count(Wrappers.<Notification>lambdaQuery()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadFlag, 0));
        data.put("unread", unread);
        data.put("list", recent(userId, 20));
        return data;
    }

    @Override
    public int markAllRead(Integer userId) {
        long unread = count(Wrappers.<Notification>lambdaQuery()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadFlag, 0));
        if (unread == 0) {
            return 0;
        }
        update(Wrappers.<Notification>lambdaUpdate()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadFlag, 0)
                .set(Notification::getReadFlag, 1));
        return (int) unread;
    }

    @Override
    public List<Notification> recent(Integer userId, int limit) {
        return list(Wrappers.<Notification>lambdaQuery()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getCreateTime)
                .last("limit " + Math.max(1, Math.min(limit, 50))));
    }
}
