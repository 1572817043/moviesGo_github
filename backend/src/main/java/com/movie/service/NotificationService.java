package com.movie.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.movie.entity.Notification;

import java.util.List;
import java.util.Map;

public interface NotificationService extends IService<Notification> {

    /** 写一条通知；失败不影响主流程，由实现内部吞异常 */
    void push(Integer userId, String type, String title, String content, String link);

    /** 最近 20 条 + 未读数 */
    Map<String, Object> overview(Integer userId);

    int markAllRead(Integer userId);

    List<Notification> recent(Integer userId, int limit);
}
