package com.movie.controller;

import com.movie.common.Result;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.entity.User;
import com.movie.service.OrderService;
import com.movie.service.PaymentService;
import com.movie.service.ScreeningService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;
    private final OrderService orderService;
    private final ScreeningService screeningService;

    @PostMapping("/pay/{orderId}")
    public Result<?> pay(@PathVariable Integer orderId, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录后再支付");
        }
        Order order = orderService.getById(orderId);
        if (order == null) {
            return Result.error(404, "订单不存在");
        }
        if (!"admin".equals(user.getRole()) && !user.getId().equals(order.getUserId())) {
            return Result.error(403, "只能支付自己的订单");
        }
        Screening screening = screeningService.getById(order.getScreeningId());
        if (screening != null && screening.getStartTime() != null
                && !screening.getStartTime().isAfter(java.time.LocalDateTime.now())) {
            return Result.error(400, "该场次已开场，无法支付");
        }
        boolean success = paymentService.processPayment(orderId);
        if (success) {
            return Result.success("支付成功");
        }
        return Result.error(400, "支付失败，订单状态不允许支付");
    }
}
