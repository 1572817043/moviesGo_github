package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Coupon;
import com.movie.entity.UserCoupon;
import com.movie.mapper.CouponMapper;
import com.movie.mapper.UserCouponMapper;
import com.movie.service.CouponService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CouponServiceImpl implements CouponService {

    private final CouponMapper couponMapper;
    private final UserCouponMapper userCouponMapper;
    private final JdbcTemplate jdbcTemplate;

    /** 首次启动准备三档券；已有数据时只补发老用户券，不覆盖运营调整 */
    @PostConstruct
    public void initTemplates() {
        Long count = couponMapper.selectCount(null);
        if (count != null && count > 0) {
            grantMissing();
            return;
        }
        insert("新人立减 10 元", "50", "10", 30);
        insert("满 100 减 25", "100", "25", 30);
        insert("满 150 减 40", "150", "40", 30);
        grantMissing();
    }

    /** 给没有任何券的普通用户补一张：换机部署后所有演示账号都能直接选券 */
    private void grantMissing() {
        try {
            Coupon coupon = couponMapper.selectOne(Wrappers.<Coupon>lambdaQuery()
                    .eq(Coupon::getStatus, "active")
                    .orderByAsc(Coupon::getThreshold)
                    .last("limit 1"));
            if (coupon == null) {
                return;
            }
            jdbcTemplate.update("""
                    INSERT INTO user_coupon (user_id, coupon_id, status, expire_at, create_time)
                    SELECT u.id, ?, 'unused', DATE_ADD(NOW(), INTERVAL 30 DAY), NOW()
                    FROM users u
                    LEFT JOIN user_coupon uc ON uc.user_id = u.id
                    WHERE uc.id IS NULL AND u.role <> 'admin'
                    """, coupon.getId());
        } catch (Exception ignored) {
            // 补发失败不影响启动
        }
    }

    private void insert(String name, String threshold, String amount, int validDays) {
        Coupon coupon = new Coupon();
        coupon.setName(name);
        coupon.setThreshold(new BigDecimal(threshold));
        coupon.setAmount(new BigDecimal(amount));
        coupon.setTotal(10000);
        coupon.setClaimed(0);
        coupon.setValidDays(validDays);
        coupon.setStatus("active");
        coupon.setCreateTime(LocalDateTime.now());
        couponMapper.insert(coupon);
    }

    @Override
    public List<UserCoupon> myCoupons(Integer userId) {
        List<UserCoupon> list = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .orderByAsc(UserCoupon::getStatus)
                .orderByAsc(UserCoupon::getExpireAt));
        if (list.isEmpty()) {
            return list;
        }
        List<Integer> ids = list.stream().map(UserCoupon::getCouponId).distinct().toList();
        Map<Integer, Coupon> coupons = couponMapper.selectBatchIds(ids).stream()
                .collect(java.util.stream.Collectors.toMap(Coupon::getId, c -> c, (a, b) -> a));
        LocalDateTime now = LocalDateTime.now();
        List<UserCoupon> valid = new ArrayList<>();
        for (UserCoupon uc : list) {
            Coupon coupon = coupons.get(uc.getCouponId());
            if (coupon == null) {
                continue;
            }
            // 过期未用的券懒标记，避免再发定时任务
            if ("unused".equals(uc.getStatus()) && uc.getExpireAt() != null && uc.getExpireAt().isBefore(now)) {
                uc.setStatus("expired");
                userCouponMapper.updateById(uc);
            }
            uc.setName(coupon.getName());
            uc.setThreshold(coupon.getThreshold());
            uc.setAmount(coupon.getAmount());
            valid.add(uc);
        }
        return valid;
    }

    @Override
    public List<Map<String, Object>> available(Integer userId) {
        List<Coupon> coupons = couponMapper.selectList(Wrappers.<Coupon>lambdaQuery()
                .eq(Coupon::getStatus, "active")
                .orderByAsc(Coupon::getThreshold)
                .orderByAsc(Coupon::getId));
        Set<Integer> claimed = new HashSet<>();
        if (userId != null) {
            for (UserCoupon uc : userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                    .eq(UserCoupon::getUserId, userId))) {
                claimed.add(uc.getCouponId());
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Coupon coupon : coupons) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", coupon.getId());
            item.put("name", coupon.getName());
            item.put("threshold", coupon.getThreshold());
            item.put("amount", coupon.getAmount());
            item.put("validDays", coupon.getValidDays());
            item.put("total", coupon.getTotal());
            item.put("claimed", coupon.getClaimed());
            item.put("remaining", Math.max(0,
                    (coupon.getTotal() == null ? 0 : coupon.getTotal())
                            - (coupon.getClaimed() == null ? 0 : coupon.getClaimed())));
            item.put("claimedByMe", claimed.contains(coupon.getId()));
            list.add(item);
        }
        return list;
    }

    @Override
    @Transactional
    public UserCoupon claim(Integer userId, Integer couponId) {
        Coupon coupon = couponMapper.selectById(couponId);
        if (coupon == null || !"active".equals(coupon.getStatus())) {
            throw new IllegalArgumentException("该优惠券已下架");
        }
        Long has = userCouponMapper.selectCount(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getCouponId, couponId));
        if (has != null && has > 0) {
            throw new IllegalArgumentException("这张券你已经领过了");
        }
        // 带库存条件的原子扣减，避免并发超发
        int updated = couponMapper.update(null, Wrappers.<Coupon>lambdaUpdate()
                .eq(Coupon::getId, couponId)
                .eq(Coupon::getStatus, "active")
                .apply("claimed < total")
                .setSql("claimed = claimed + 1"));
        if (updated == 0) {
            throw new IllegalArgumentException("这张券已经被领完了");
        }
        int validDays = coupon.getValidDays() == null ? 30 : coupon.getValidDays();
        UserCoupon uc = new UserCoupon();
        uc.setUserId(userId);
        uc.setCouponId(couponId);
        uc.setStatus("unused");
        uc.setExpireAt(LocalDateTime.now().plusDays(validDays));
        uc.setCreateTime(LocalDateTime.now());
        userCouponMapper.insert(uc);
        uc.setName(coupon.getName());
        uc.setThreshold(coupon.getThreshold());
        uc.setAmount(coupon.getAmount());
        return uc;
    }

    @Override
    public void grantNewUser(Integer userId) {
        if (userId == null || userId <= 0) {
            return;
        }
        Long exists = userCouponMapper.selectCount(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId));
        if (exists != null && exists > 0) {
            return;
        }
        Coupon coupon = couponMapper.selectOne(Wrappers.<Coupon>lambdaQuery()
                .eq(Coupon::getStatus, "active")
                .orderByAsc(Coupon::getThreshold)
                .last("limit 1"));
        if (coupon == null) {
            return;
        }
        UserCoupon uc = new UserCoupon();
        uc.setUserId(userId);
        uc.setCouponId(coupon.getId());
        uc.setStatus("unused");
        uc.setExpireAt(LocalDateTime.now().plusDays(coupon.getValidDays() == null ? 30 : coupon.getValidDays()));
        uc.setCreateTime(LocalDateTime.now());
        userCouponMapper.insert(uc);
        couponMapper.update(null, Wrappers.<Coupon>lambdaUpdate()
                .eq(Coupon::getId, coupon.getId())
                .setSql("claimed = claimed + 1"));
    }

    @Override
    public BigDecimal discount(Integer userId, Integer userCouponId, BigDecimal base) {
        if (userCouponId == null || userCouponId <= 0) {
            return BigDecimal.ZERO;
        }
        UserCoupon uc = userCouponMapper.selectById(userCouponId);
        if (uc == null || !uc.getUserId().equals(userId)) {
            throw new IllegalArgumentException("优惠券不存在");
        }
        if (!"unused".equals(uc.getStatus())) {
            throw new IllegalArgumentException("该优惠券已使用或已过期");
        }
        if (uc.getExpireAt() != null && uc.getExpireAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("该优惠券已过期");
        }
        Coupon coupon = couponMapper.selectById(uc.getCouponId());
        if (coupon == null || !"active".equals(coupon.getStatus())) {
            throw new IllegalArgumentException("该优惠券已下架");
        }
        if (base.compareTo(coupon.getThreshold() == null ? BigDecimal.ZERO : coupon.getThreshold()) < 0) {
            throw new IllegalArgumentException("订单金额未达到 ¥" + coupon.getThreshold() + " 的使用门槛");
        }
        BigDecimal amount = coupon.getAmount() == null ? BigDecimal.ZERO : coupon.getAmount();
        return amount.min(base);
    }

    @Override
    public boolean release(Integer userCouponId, Integer orderId) {
        if (userCouponId == null || userCouponId <= 0) {
            return false;
        }
        return userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getId, userCouponId)
                .eq(UserCoupon::getStatus, "used")
                .eq(orderId != null, UserCoupon::getOrderId, orderId)
                .set(UserCoupon::getStatus, "unused")
                .set(UserCoupon::getOrderId, null)) > 0;
    }

    @Override
    public boolean markUsed(Integer userCouponId, Integer orderId) {
        if (userCouponId == null || userCouponId <= 0) {
            return false;
        }
        return userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getId, userCouponId)
                .eq(UserCoupon::getStatus, "unused")
                .set(UserCoupon::getStatus, "used")
                .set(UserCoupon::getOrderId, orderId)) > 0;
    }
}
