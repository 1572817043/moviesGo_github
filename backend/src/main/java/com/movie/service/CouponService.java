package com.movie.service;

import com.movie.entity.UserCoupon;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 优惠券：注册发新人券、下单抵扣、标记已用 */
public interface CouponService {

    List<UserCoupon> myCoupons(Integer userId);

    /** 领券中心：在架券模板 + 当前用户是否已领 */
    List<Map<String, Object>> available(Integer userId);

    /** 领取一张券；已领过、已抢完或已下架时抛 IllegalArgumentException */
    UserCoupon claim(Integer userId, Integer couponId);

    void grantNewUser(Integer userId);

    /** 计算券抵扣金额；券不可用时抛 IllegalArgumentException */
    BigDecimal discount(Integer userId, Integer userCouponId, BigDecimal base);

    boolean markUsed(Integer userCouponId, Integer orderId);

    /** 订单取消/退票时把券退回未使用状态 */
    boolean release(Integer userCouponId, Integer orderId);
}
