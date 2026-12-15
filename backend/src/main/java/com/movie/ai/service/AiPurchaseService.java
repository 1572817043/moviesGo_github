package com.movie.ai.service;

import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.mapper.ScreeningMapper;
import com.movie.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 由 AI 助手发起的下单：复用既有 orderService.createOrder，
 * 座位按用户偏好（前/中/后）由系统挑选，订单为待支付状态，用户自行到「我的订单」付款。
 */
@Service
@RequiredArgsConstructor
public class AiPurchaseService {

    private final OrderService orderService;
    private final ScreeningMapper screeningMapper;
    private final AiSeatService seatService;

    public Map<String, Object> createOrder(Integer userId, Integer screeningId, Integer count, String zone) {
        if (userId == null) {
            throw new IllegalStateException("请先登录后再让助手下单");
        }
        int size = count == null ? 1 : count;
        if (size < 1 || size > 6) {
            throw new IllegalArgumentException("单次购票张数需在 1 到 6 之间");
        }

        Screening screening = screeningMapper.selectById(screeningId);
        if (screening == null) {
            throw new IllegalArgumentException("场次不存在");
        }
        if (screening.getStartTime() != null && screening.getStartTime().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("该场次已开场，无法购票");
        }

        List<String> seats = seatService.pick(screening, size, zone);
        if (seats.size() < size) {
            throw new IllegalArgumentException("余座不足，无法分配 " + size + " 个座位");
        }

        Order order = orderService.createOrder(userId, screeningId, seats);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", order.getId());
        result.put("seats", seats);
        result.put("totalPrice", order.getTotalPrice());
        result.put("status", order.getStatus());
        result.put("screeningId", screeningId);
        result.put("movieId", screening.getMovieId());
        result.put("zone", seatService.normalizeZone(zone));
        return result;
    }
}
