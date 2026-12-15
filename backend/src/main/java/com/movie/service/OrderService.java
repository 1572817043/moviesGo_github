package com.movie.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.movie.entity.Order;

import java.util.List;
import java.util.Map;

public interface OrderService extends IService<Order> {

    Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers);

    /** 带优惠券的下单：自动叠加会员折扣，券抵扣成功后标记已用 */
    Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers, Integer userCouponId);

    /** 带儿童票的下单：childCount 张按五折，仅亲子场可用 */
    Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers,
                      Integer userCouponId, Integer childCount);

    void cancelOrder(Integer orderId, Integer userId);

    /** 退票预览：可退状态、距开场时长、手续费与退款金额 */
    Map<String, Object> refundInfo(Integer orderId, Integer userId);

    /** 退票：按开场时间分档收手续费，回补座位并写通知 */
    Map<String, Object> refundOrder(Integer orderId, Integer userId);

    Page<Order> pageMyOrders(Integer userId, int current, int size);

    Page<Order> pageAdminOrders(int current, int size, String keyword, String status);
}
