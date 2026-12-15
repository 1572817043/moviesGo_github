package com.movie.controller;

import com.movie.common.Result;
import com.movie.entity.User;
import com.movie.entity.UserCoupon;
import com.movie.service.CouponService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 我的优惠券：注册赠券、下单页选券共用 */
@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponService couponService;

    @GetMapping("/my")
    public Result<List<UserCoupon>> my(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        if (!(user instanceof User u)) {
            return Result.error(401, "请先登录");
        }
        return Result.success(couponService.myCoupons(u.getId()));
    }

    /** 领券中心：游客也能浏览，登录后多返回「是否已领」 */
    @GetMapping("/available")
    public Result<List<Map<String, Object>>> available(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        Integer userId = user instanceof User u ? u.getId() : null;
        return Result.success(couponService.available(userId));
    }

    @PostMapping("/{id}/claim")
    public Result<UserCoupon> claim(@PathVariable Integer id, HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        if (!(user instanceof User u)) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success("领取成功", couponService.claim(u.getId(), id));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
