package com.movie.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Order;
import com.movie.entity.User;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.UserMapper;
import com.movie.service.NotificationService;
import com.movie.service.PaymentService;
import com.movie.service.RecommendService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;

/**
 * 支付：把 pending 订单置为已出票，并生成 8 位取票码。
 * 真实项目里这一步是微信/支付宝回调，这里保留同样的状态校验语义。
 */
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderMapper orderMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final RecommendService recommendService;

    @Override
    @Transactional
    public boolean processPayment(Integer orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !OrderServiceImpl.STATUS_PENDING.equals(order.getStatus())) {
            return false;
        }
        String ticketCode = nextTicketCode();
        LocalDateTime now = LocalDateTime.now();

        LambdaUpdateWrapper<Order> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderServiceImpl.STATUS_PENDING)
                .set(Order::getStatus, OrderServiceImpl.STATUS_TICKETED)
                .set(Order::getPayTime, now)
                .set(Order::getTicketTime, now)
                .set(Order::getTicketCode, ticketCode)
                // 改签补款完成后清掉待补金额
                .set(Order::getChangeDue, java.math.BigDecimal.ZERO);
        boolean paid = orderMapper.update(null, wrapper) > 0;
        if (paid) {
            recommendService.invalidate();
            upgradeMember(order);
            notificationService.push(order.getUserId(), "order",
                    "出票成功",
                    "订单 #" + orderId + " 已出票，取票码 " + ticketCode + "，请提前到影院自助机取票。",
                    "/account/orders");
        }
        return paid;
    }

    /** 累计消费满 1000 升银卡、满 3000 升金卡；下单时按等级自动折扣 */
    private void upgradeMember(Order order) {
        User user = userMapper.selectById(order.getUserId());
        if (user == null) {
            return;
        }
        BigDecimal spent = user.getTotalSpent() == null ? BigDecimal.ZERO : user.getTotalSpent();
        BigDecimal paid;
        BigDecimal changeDue = order.getChangeDue() == null ? BigDecimal.ZERO : order.getChangeDue();
        if (changeDue.compareTo(BigDecimal.ZERO) > 0) {
            // 改签补款只计新增的差价，不能把整张票再算一次
            paid = changeDue;
        } else {
            // 下单时 totalPrice 已是会员折扣与优惠券之后的实付金额，不能再减 discountAmount
            paid = order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice();
        }
        spent = spent.add(paid);
        String level = spent.compareTo(new BigDecimal("3000")) >= 0 ? "gold"
                : spent.compareTo(new BigDecimal("1000")) >= 0 ? "silver" : "normal";
        user.setTotalSpent(spent);
        user.setMemberLevel(level);
        userMapper.updateById(user);
    }

    /** 8 位数字，避免与已有码重复；冲突时重试，极端情况下退化为时间戳后 8 位 */
    private String nextTicketCode() {
        for (int i = 0; i < 6; i++) {
            String code = String.format("%08d", RANDOM.nextInt(100_000_000));
            Long count = orderMapper.selectCount(Wrappers.<Order>lambdaQuery()
                    .eq(Order::getTicketCode, code));
            if (count == null || count == 0) {
                return code;
            }
        }
        return String.valueOf(System.currentTimeMillis()).substring(5);
    }
}
