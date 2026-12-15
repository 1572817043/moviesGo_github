package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.ai.service.AiSeatService;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.OrderMapper;
import com.movie.service.NotificationService;
import com.movie.service.OrderChangeService;
import com.movie.service.ScreeningService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 改签实现：只换同影片场次，不换片；金额按新场票价重算 */
@Service
@RequiredArgsConstructor
public class OrderChangeServiceImpl implements OrderChangeService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final OrderMapper orderMapper;
    private final ScreeningService screeningService;
    private final MovieMapper movieMapper;
    private final NotificationService notificationService;
    private final AiSeatService seatService;

    @Override
    public List<Map<String, Object>> options(Integer orderId, Integer userId) {
        Order order = load(orderId, userId);
        Screening old = requireChangeable(order);
        int count = seatCount(order);
        LocalDateTime now = LocalDateTime.now();

        List<Screening> candidates = screeningService.lambdaQuery()
                .eq(Screening::getMovieId, order.getMovieId())
                .ne(Screening::getId, old.getId())
                .gt(Screening::getStartTime, now.plusMinutes(30))
                .orderByAsc(Screening::getStartTime)
                .last("limit 12")
                .list();

        List<Map<String, Object>> list = new ArrayList<>();
        for (Screening s : candidates) {
            int remaining = s.getRemainingSeats() == null ? 0 : s.getRemainingSeats();
            if (remaining < count) {
                continue;
            }
            BigDecimal newTotal = priceOf(s).multiply(BigDecimal.valueOf(count)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal diff = newTotal.subtract(order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("screeningId", s.getId());
            item.put("date", s.getStartTime().toLocalDate().toString());
            item.put("time", s.getStartTime().format(TIME_FMT));
            item.put("hall", s.getHallNumber());
            item.put("price", priceOf(s));
            item.put("remaining", remaining);
            item.put("newTotal", newTotal);
            item.put("diff", diff);
            list.add(item);
        }
        return list;
    }

    @Override
    @Transactional
    public Map<String, Object> change(Integer orderId, Integer userId, Integer newScreeningId) {
        Order order = load(orderId, userId);
        Screening old = requireChangeable(order);
        if (newScreeningId == null || newScreeningId.equals(old.getId())) {
            throw new IllegalArgumentException("请选择新的场次");
        }
        Screening target = screeningService.getById(newScreeningId);
        if (target == null || !target.getMovieId().equals(order.getMovieId())) {
            throw new IllegalArgumentException("只能改签到同一部影片的其他场次");
        }
        if (target.getStartTime() == null || !target.getStartTime().isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("目标场次已开场");
        }
        int count = seatCount(order);
        List<String> newSeats = swapSeats(old, target, order);

        BigDecimal newTotal = priceOf(target).multiply(BigDecimal.valueOf(count)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal diff = newTotal.subtract(order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice());
        LocalDateTime now = LocalDateTime.now();

        if (order.getOriginalScreeningId() == null) {
            order.setOriginalScreeningId(old.getId());
        }
        order.setScreeningId(target.getId());
        order.setSeatNumber(String.join(",", newSeats));
        order.setTotalPrice(newTotal);
        order.setChangeCount(1);
        order.setChangeTime(now);
        order.setChildCount(0);
        if (diff.signum() > 0) {
            // 需补差价：转待支付，补款后重新出票；旧取票码立即作废
            order.setStatus("pending");
            order.setChangeDue(diff);
            order.setChangeRefund(BigDecimal.ZERO);
            order.setTicketCode(null);
        } else {
            order.setChangeDue(BigDecimal.ZERO);
            order.setChangeRefund(diff.negate());
        }
        orderMapper.updateById(order);
        if (diff.signum() > 0) {
            // updateById 会忽略 null 字段，旧取票码要显式清掉，避免待补款期间拿旧码取票
            orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                    .eq(Order::getId, orderId)
                    .set(Order::getTicketCode, null));
        }

        Movie movie = movieMapper.selectById(target.getMovieId());
        String title = movie == null ? "影片" : movie.getTitle();
        String when = target.getStartTime().toLocalDate() + " " + target.getStartTime().format(TIME_FMT);
        String seatText = String.join("、", newSeats);
        String content = diff.signum() > 0
                ? "订单 #" + orderId + " 已改签到 " + when + " " + target.getHallNumber() + "（座位 " + seatText
                + "），需补差价 ¥" + diff + "，请在我的订单完成支付。"
                : "订单 #" + orderId + " 已改签到 " + when + " " + target.getHallNumber() + "（座位 " + seatText + "）"
                + (diff.signum() < 0 ? "，差额 ¥" + diff.negate() + " 将原路退回。" : "。");
        notificationService.push(order.getUserId(), "order", "改签成功", content, "/account/orders");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("movie", title);
        result.put("date", target.getStartTime().toLocalDate().toString());
        result.put("time", target.getStartTime().format(TIME_FMT));
        result.put("hall", target.getHallNumber());
        result.put("newTotal", newTotal);
        result.put("seats", newSeats);
        result.put("diff", diff);
        result.put("needPay", diff.signum() > 0);
        result.put("refund", diff.signum() < 0 ? diff.negate() : BigDecimal.ZERO);
        result.put("status", order.getStatus());
        if (diff.signum() > 0) {
            result.put("payUrl", "/api/payment/pay/" + orderId);
        }
        return result;
    }

    /** 新场次重新分配座位：原座位可能已被别人买走，直接沿用会超卖；先占新场再回补旧场 */
    private List<String> swapSeats(Screening old, Screening target, Order order) {
        int count = seatCount(order);
        int remaining = target.getRemainingSeats() == null ? 0 : target.getRemainingSeats();
        if (remaining < count) {
            throw new IllegalStateException("目标场次余座不足，仅剩 " + remaining + " 个");
        }
        List<String> newSeats = seatService.pick(target, count, "middle");
        if (newSeats.size() < count) {
            throw new IllegalStateException("目标场次可选座位不足 " + count + " 个");
        }
        boolean took = screeningService.lambdaUpdate()
                .eq(Screening::getId, target.getId())
                .eq(Screening::getVersion, target.getVersion())
                .set(Screening::getRemainingSeats, remaining - count)
                .set(Screening::getVersion, target.getVersion() + 1)
                .update();
        if (!took) {
            throw new RuntimeException("系统繁忙，改签失败，请重试");
        }
        boolean back = screeningService.lambdaUpdate()
                .eq(Screening::getId, old.getId())
                .eq(Screening::getVersion, old.getVersion())
                .set(Screening::getRemainingSeats, (old.getRemainingSeats() == null ? 0 : old.getRemainingSeats()) + count)
                .set(Screening::getVersion, old.getVersion() + 1)
                .update();
        if (!back) {
            throw new RuntimeException("系统繁忙，改签失败，请重试");
        }
        return newSeats;
    }

    private Order load(Integer orderId, Integer userId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new IllegalArgumentException("只能操作自己的订单");
        }
        return order;
    }

    /** 只有已支付/已出票、未开场且距开场 2 小时以上、未改签过的订单可以改 */
    private Screening requireChangeable(Order order) {
        if (!List.of("paid", "ticketed").contains(order.getStatus())) {
            throw new IllegalStateException("该订单状态不可改签");
        }
        if (order.getChangeCount() != null && order.getChangeCount() > 0) {
            throw new IllegalStateException("每张订单只能改签一次");
        }
        Screening old = screeningService.getById(order.getScreeningId());
        if (old == null || old.getStartTime() == null) {
            throw new IllegalStateException("原场次不存在");
        }
        if (!old.getStartTime().isAfter(LocalDateTime.now().plusHours(2))) {
            throw new IllegalStateException("开场前 2 小时内不支持改签");
        }
        return old;
    }

    private int seatCount(Order order) {
        return order.getSeatNumber() == null || order.getSeatNumber().isBlank()
                ? 1 : order.getSeatNumber().split(",").length;
    }

    private BigDecimal priceOf(Screening screening) {
        return screening.getPrice() == null ? BigDecimal.ZERO : screening.getPrice();
    }
}
