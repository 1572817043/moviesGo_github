package com.movie.task;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.ScreeningMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单生命周期：
 * 1. pending 超时自动取消并回补座位（默认 15 分钟）
 * 2. 场次结束后 paid/ticketed 自动完成
 *
 * 关键点：先做「状态条件更新」，更新成功才回补座位，避免与用户支付/取消并发时重复加座位。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderLifecycleTask {

    private final OrderMapper orderMapper;
    private final ScreeningMapper screeningMapper;

    @Value("${app.order.pending-timeout-minutes:15}")
    private int pendingTimeoutMinutes;

    /** 每分钟扫一次超时未支付订单 */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void cancelExpiredPending() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(pendingTimeoutMinutes);
        // 改签待补款的订单按 changeTime 计时，不能被原下单时间误伤（createTime 可能是几天前）
        List<Order> expired = orderMapper.selectList(Wrappers.<Order>lambdaQuery()
                .eq(Order::getStatus, "pending")
                .lt(Order::getCreateTime, deadline)
                .and(w -> w.isNull(Order::getChangeCount).or().eq(Order::getChangeCount, 0))
                .last("limit 200"));
        int cancelled = 0;
        for (Order order : expired) {
            int updated = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, "pending")
                    .set(Order::getStatus, "cancelled")
                    .set(Order::getCancelTime, LocalDateTime.now()));
            if (updated == 1) {
                restoreSeats(order);
                cancelled++;
            }
        }
        if (cancelled > 0) {
            log.info("[订单任务] 超时未支付自动取消 {} 单", cancelled);
        }
    }

    /** 每 10 分钟把已散场的订单置为 completed */
    @Scheduled(fixedDelay = 600_000L, initialDelay = 60_000L)
    public void completeFinished() {
        LocalDateTime now = LocalDateTime.now();
        List<Order> rows = orderMapper.selectList(Wrappers.<Order>lambdaQuery()
                .in(Order::getStatus, List.of("paid", "ticketed"))
                .last("limit 500"));
        int completed = 0;
        for (Order order : rows) {
            Screening screening = screeningMapper.selectById(order.getScreeningId());
            if (screening == null || screening.getEndTime() == null || screening.getEndTime().isAfter(now)) {
                continue;
            }
            int updated = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .in(Order::getStatus, List.of("paid", "ticketed"))
                    .set(Order::getStatus, "completed"));
            if (updated == 1) {
                completed++;
            }
        }
        if (completed > 0) {
            log.info("[订单任务] 场次结束自动完成 {} 单", completed);
        }
    }

    /** 回补座位：不清零、不超过总座位数 */
    private void restoreSeats(Order order) {
        Screening screening = screeningMapper.selectById(order.getScreeningId());
        if (screening == null) {
            return;
        }
        int count = order.getSeatNumber() == null ? 0 : order.getSeatNumber().split(",").length;
        int remaining = Math.min(screening.getTotalSeats() == null ? 0 : screening.getTotalSeats(),
                (screening.getRemainingSeats() == null ? 0 : screening.getRemainingSeats()) + count);
        screeningMapper.update(null, new LambdaUpdateWrapper<Screening>()
                .eq(Screening::getId, screening.getId())
                .set(Screening::getRemainingSeats, remaining)
                .setSql("version = version + 1"));
    }
}
