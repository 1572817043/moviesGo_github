package com.movie.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.movie.common.Result;
import com.movie.entity.Order;
import com.movie.entity.User;
import com.movie.service.OrderChangeService;
import com.movie.service.OrderService;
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

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final OrderChangeService orderChangeService;

    @PostMapping
    public Result<Order> create(@RequestBody Map<String, Object> body, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录后再下单");
        }
        Integer screeningId = (Integer) body.get("screeningId");
        @SuppressWarnings("unchecked")
        List<String> seatNumbers = (List<String>) body.get("seatNumbers");
        Integer couponId = body.get("userCouponId") instanceof Number n ? n.intValue() : null;
        Integer childCount = body.get("childCount") instanceof Number c ? c.intValue() : 0;
        Order order = orderService.createOrder(user.getId(), screeningId, seatNumbers, couponId, childCount);
        return Result.success("下单成功", order);
    }

    @GetMapping
    public Result<Page<Order>> list(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "10") int size,
                                    HttpSession session) {
        User user = (User) session.getAttribute("user");
        return Result.success(orderService.pageMyOrders(user.getId(), page, size));
    }

    @GetMapping("/my")
    public Result<Page<Order>> myOrders(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "10") int size,
                                        HttpSession session) {
        User user = (User) session.getAttribute("user");
        return Result.success(orderService.pageMyOrders(user.getId(), page, size));
    }

    @GetMapping("/{id}")
    public Result<Order> detail(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        Order order = orderService.getById(id);
        if (order == null) {
            return Result.error(404, "订单不存在");
        }
        if (user == null || (!user.getId().equals(order.getUserId()) && !"admin".equals(user.getRole()))) {
            return Result.error(403, "无权查看该订单");
        }
        return Result.success(order);
    }

    @PutMapping("/{id}/cancel")
    public Result<Void> cancel(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        orderService.cancelOrder(id, user.getId());
        return Result.success("取消成功", null);
    }

    /** 退票预览：前端弹窗先展示手续费与退款金额，确认后再提交 */
    /** 可改签场次与差价 */
    @GetMapping("/{id}/change-options")
    public Result<List<Map<String, Object>>> changeOptions(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success(orderChangeService.options(id, user.getId()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /** 执行改签：同影片换场次，多退少补 */
    @PostMapping("/{id}/change")
    public Result<Map<String, Object>> change(@PathVariable Integer id,
                                              @RequestBody Map<String, Object> body,
                                              HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        Integer newScreeningId = body.get("newScreeningId") instanceof Number n ? n.intValue() : null;
        try {
            Map<String, Object> result = orderChangeService.change(id, user.getId(), newScreeningId);
            return Result.success(Boolean.TRUE.equals(result.get("needPay"))
                    ? "改签成功，请补差价后出票" : "改签成功", result);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @GetMapping("/{id}/refund-info")
    public Result<Map<String, Object>> refundInfo(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success(orderService.refundInfo(id, user.getId()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @PostMapping("/{id}/refund")
    public Result<Map<String, Object>> refund(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success("退票成功，票款将原路退回", orderService.refundOrder(id, user.getId()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpSession session) {
        User user = (User) session.getAttribute("user");
        Order order = orderService.getById(id);
        if (order == null) {
            return Result.error(404, "订单不存在");
        }
        if (user == null || (!user.getId().equals(order.getUserId()) && !"admin".equals(user.getRole()))) {
            return Result.error(403, "无权删除该订单");
        }
        orderService.removeById(id);
        return Result.success("删除成功", null);
    }

    @PutMapping("/{id}")
    public Result<Order> updateStatus(@PathVariable Integer id,
                                      @RequestBody Map<String, String> body,
                                      HttpSession session) {
        // 普通用户曾用这个接口把订单直接置为 paid，绕过了支付校验；收紧为管理员专用
        User user = (User) session.getAttribute("user");
        if (user == null || !"admin".equals(user.getRole())) {
            return Result.error(403, "订单状态仅管理员可修改，支付请调用 /api/payment/pay/{orderId}");
        }
        Order order = orderService.getById(id);
        if (order == null) {
            return Result.error(404, "订单不存在");
        }
        String status = body.get("status");
        if (status == null || status.isEmpty()) {
            return Result.error(400, "状态不能为空");
        }
        order.setStatus(status);
        orderService.updateById(order);
        return Result.success("状态更新成功", order);
    }

    @GetMapping("/admin")
    public Result<Page<Order>> adminOrders(@RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "10") int size,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String status) {
        return Result.success(orderService.pageAdminOrders(page, size, keyword, status));
    }

    @GetMapping("/screening/{screeningId}/seats")
    public Result<List<String>> occupiedSeats(@PathVariable Integer screeningId) {
        List<Order> orders = orderService.lambdaQuery()
                .eq(Order::getScreeningId, screeningId)
                .in(Order::getStatus, "paid", "ticketed", "completed")
                .list();
        List<String> seats = orders.stream()
                .map(Order::getSeatNumber)
                .flatMap(s -> Arrays.stream(s.split(",")))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        return Result.success(seats);
    }
}
