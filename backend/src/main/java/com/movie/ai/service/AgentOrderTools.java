package com.movie.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.entity.UserCoupon;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.ScreeningMapper;
import com.movie.service.CouponService;
import com.movie.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单相关工具：查订单、退票报价、确认后退票、我的优惠券。
 * 退票走「报价 → 用户确认 → 带 token 执行」，模型不能一句话直接退。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrderTools {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final long TOKEN_TTL_SECONDS = 300;

    private final OrderMapper orderMapper;
    private final MovieMapper movieMapper;
    private final ScreeningMapper screeningMapper;
    private final OrderService orderService;
    private final CouponService couponService;

    /** 退票报价缓存：同一会话 5 分钟内报价过，才允许执行退票 */
    private record Quote(int orderId, int userId, long expireAt) {
    }

    private final Map<String, Quote> quotes = new java.util.concurrent.ConcurrentHashMap<>();

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 订单详情：状态、影片、场次、座位、金额、取票码、可退信息 */
    public String detail(Map<String, Object> args, List<Map<String, Object>> steps,
                         Integer userId) throws Exception {
        if (userId == null) {
            return error(steps, "get_order_detail", "查询订单详情", args, "请先登录后查看订单");
        }
        Integer orderId = intArg(args.get("orderId"));
        Order order = orderId <= 0 ? null : orderMapper.selectById(orderId);
        if (order == null || !userId.equals(order.getUserId())) {
            return error(steps, "get_order_detail", "查询订单详情", args, "没有找到这笔订单，请确认订单号");
        }
        Movie movie = order.getMovieId() == null ? null : movieMapper.selectById(order.getMovieId());
        Screening screening = order.getScreeningId() == null ? null
                : screeningMapper.selectById(order.getScreeningId());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.getId());
        data.put("status", statusText(order.getStatus()));
        data.put("movie", movie == null ? "" : movie.getTitle());
        data.put("showTime", screening == null || screening.getStartTime() == null ? ""
                : screening.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        data.put("hall", screening == null ? "" : screening.getHallNumber());
        data.put("seats", order.getSeatNumber());
        data.put("seatCount", order.getSeatNumber() == null ? 0 : order.getSeatNumber().split(",").length);
        data.put("totalPrice", order.getTotalPrice());
        data.put("discountAmount", order.getDiscountAmount());
        data.put("couponId", order.getCouponId());
        data.put("ticketCode", order.getTicketCode());
        data.put("createdAt", order.getCreateTime() == null ? "" : order.getCreateTime().format(TIME));
        data.put("changeCount", order.getChangeCount() == null ? 0 : order.getChangeCount());
        try {
            Map<String, Object> quote = orderService.refundInfo(order.getId(), userId);
            data.put("refundable", quote.get("refundable"));
            data.put("refundPolicy", quote.get("message"));
            data.put("refundFee", quote.get("refundFee"));
            data.put("refundAmount", quote.get("refundAmount"));
        } catch (Exception e) {
            data.put("refundable", false);
            data.put("refundPolicy", e.getMessage());
        }

        Map<String, Object> step = baseStep("get_order_detail", "查询订单详情", args);
        step.put("summary", data.get("movie") + " · " + data.get("status"));
        steps.add(step);
        return objectMapper.writeValueAsString(data);
    }

    /** 退票报价：返回手续费与可退金额，并在服务端记下「已报价」凭证 */
    public String quote(Map<String, Object> args, List<Map<String, Object>> steps,
                        Integer userId, String sessionKey) throws Exception {
        if (userId == null) {
            return error(steps, "get_refund_quote", "计算退票手续费", args, "请先登录后退票");
        }
        Integer orderId = intArg(args.get("orderId"));
        if (orderId <= 0) {
            return error(steps, "get_refund_quote", "计算退票手续费", args, "请提供订单号");
        }
        try {
            Map<String, Object> quote = new LinkedHashMap<>(orderService.refundInfo(orderId, userId));
            // Jackson 没注册 JavaTime 模块，时间字段先转字符串再返回
            if (quote.get("showTime") instanceof LocalDateTime showTime) {
                quote.put("showTime", showTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            }
            long expires = System.currentTimeMillis() / 1000 + TOKEN_TTL_SECONDS;
            quotes.put(quoteKey(sessionKey, userId), new Quote(orderId, userId, expires));
            quote.put("confirmHint", "先把手续费和退款金额告诉用户，用户明确确认后再退");
            Map<String, Object> step = baseStep("get_refund_quote", "计算退票手续费", args);
            step.put("summary", "手续费 ¥" + quote.get("refundFee") + "，可退 ¥" + quote.get("refundAmount"));
            steps.add(step);
            return objectMapper.writeValueAsString(quote);
        } catch (Exception e) {
            return error(steps, "get_refund_quote", "计算退票手续费", args, e.getMessage());
        }
    }

    /** 执行退票：服务端校验 5 分钟内报过价，且订单属于当前用户 */
    public String refund(Map<String, Object> args, List<Map<String, Object>> steps,
                         Integer userId, String sessionKey) throws Exception {
        if (userId == null) {
            return error(steps, "refund_order", "提交退票", args, "请先登录后退票");
        }
        Integer orderId = intArg(args.get("orderId"));
        if (orderId <= 0) {
            return error(steps, "refund_order", "提交退票", args, "请提供订单号");
        }
        Order existing = orderMapper.selectById(orderId);
        if (existing != null && userId.equals(existing.getUserId()) && "refunded".equals(existing.getStatus())) {
            Map<String, Object> done = new LinkedHashMap<>();
            done.put("orderId", orderId);
            done.put("status", "已退票");
            done.put("refundFee", existing.getRefundFee());
            done.put("refundAmount", existing.getRefundAmount());
            done.put("alreadyRefunded", true);
            return objectMapper.writeValueAsString(done);
        }
        Quote quote = quotes.get(quoteKey(sessionKey, userId));
        if (quote == null || quote.orderId() != orderId || quote.userId() != userId) {
            return error(steps, "refund_order", "提交退票", args,
                    "还没算过这笔订单的退票手续费，请先报价并让用户确认后再退");
        }
        if (quote.expireAt() < System.currentTimeMillis() / 1000) {
            quotes.remove(quoteKey(sessionKey, userId));
            return error(steps, "refund_order", "提交退票", args,
                    "退票确认已超过 5 分钟，请重新计算手续费");
        }
        try {
            Map<String, Object> result = plain(orderService.refundOrder(orderId, userId));
            String json = objectMapper.writeValueAsString(result);
            quotes.remove(quoteKey(sessionKey, userId));
            Map<String, Object> step = baseStep("refund_order", "提交退票", args);
            step.put("summary", "已退票，退款 ¥" + result.get("refundAmount"));
            steps.add(step);
            return json;
        } catch (Exception e) {
            return error(steps, "refund_order", "提交退票", args, e.getMessage());
        }
    }

    /** 把 Map 里的 LocalDateTime 转成字符串，避免 Jackson 序列化失败 */
    private Map<String, Object> plain(Map<String, Object> source) {
        Map<String, Object> out = new LinkedHashMap<>();
        source.forEach((key, value) -> out.put(key,
                value instanceof LocalDateTime dt ? dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : value));
        return out;
    }

    private String quoteKey(String sessionKey, Integer userId) {
        return (sessionKey == null ? "u" + userId : sessionKey) + ":" + userId;
    }

    /** 我的优惠券：可用/已用/过期，含门槛与面额 */
    public String coupons(Map<String, Object> args, List<Map<String, Object>> steps,
                          Integer userId) throws Exception {
        if (userId == null) {
            return error(steps, "list_my_coupons", "查询优惠券", args, "请先登录后查看优惠券");
        }
        List<UserCoupon> list = couponService.myCoupons(userId);
        List<Map<String, Object>> items = new ArrayList<>();
        int usable = 0;
        for (UserCoupon uc : list) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", uc.getName());
            item.put("amount", uc.getAmount());
            item.put("threshold", uc.getThreshold());
            item.put("status", couponStatus(uc.getStatus()));
            item.put("expireAt", uc.getExpireAt() == null ? "" : uc.getExpireAt().toLocalDate().toString());
            items.add(item);
            if ("unused".equals(uc.getStatus())) {
                usable++;
            }
        }
        Map<String, Object> step = baseStep("list_my_coupons", "查询优惠券", args);
        step.put("count", items.size());
        step.put("summary", items.isEmpty() ? "没有优惠券" : "共 " + items.size() + " 张，可用 " + usable + " 张");
        steps.add(step);
        return objectMapper.writeValueAsString(Map.of("coupons", items, "usableCount", usable));
    }

    /** 可领取的券（领券中心），可按预计订单金额标注是否达到门槛 */
    public String claimable(Map<String, Object> args, List<Map<String, Object>> steps,
                            Integer userId) throws Exception {
        if (userId == null) {
            return error(steps, "list_claimable_coupons", "查询可领券", args, "请先登录后查看可领券");
        }
        BigDecimal amount = decimalArg(args.get("amount"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> coupon : couponService.available(userId)) {
            if (Boolean.TRUE.equals(coupon.get("claimedByMe"))) {
                continue;
            }
            Object remaining = coupon.get("remaining");
            if (remaining instanceof Number n && n.intValue() <= 0) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("couponId", coupon.get("id"));
            item.put("name", coupon.get("name"));
            item.put("amount", coupon.get("amount"));
            item.put("threshold", coupon.get("threshold"));
            item.put("validDays", coupon.get("validDays"));
            if (amount != null) {
                BigDecimal threshold = decimalArg(coupon.get("threshold"));
                item.put("applicable", threshold != null && amount.compareTo(threshold) >= 0);
            }
            items.add(item);
        }
        Map<String, Object> step = baseStep("list_claimable_coupons", "查询可领券", args);
        step.put("count", items.size());
        step.put("summary", items.isEmpty() ? "暂无可领优惠券" : "有 " + items.size() + " 张可领");
        steps.add(step);
        return objectMapper.writeValueAsString(Map.of("coupons", items, "count", items.size()));
    }

    /** 领取一张可领券；必须由用户明确同意后调用 */
    public String claimCoupon(Map<String, Object> args, List<Map<String, Object>> steps,
                              Integer userId) throws Exception {
        if (userId == null) {
            return error(steps, "claim_coupon", "领取优惠券", args, "请先登录后再领券");
        }
        int couponId = intArg(args.get("couponId"));
        if (couponId <= 0) {
            return error(steps, "claim_coupon", "领取优惠券", args, "缺少券编号");
        }
        try {
            UserCoupon uc = couponService.claim(userId, couponId);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", uc.getName());
            item.put("amount", uc.getAmount());
            item.put("threshold", uc.getThreshold());
            item.put("expireAt", uc.getExpireAt() == null ? ""
                    : uc.getExpireAt().toLocalDate().toString());
            Map<String, Object> step = baseStep("claim_coupon", "领取优惠券", args);
            step.put("summary", "已领取「" + uc.getName() + "」");
            steps.add(step);
            return objectMapper.writeValueAsString(Map.of("coupon", item, "success", true));
        } catch (IllegalArgumentException e) {
            return error(steps, "claim_coupon", "领取优惠券", args, e.getMessage());
        }
    }

    private BigDecimal decimalArg(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Map<String, Object> baseStep(String tool, String label, Map<String, Object> args) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", tool);
        step.put("label", label);
        step.put("args", args);
        return step;
    }

    private String error(List<Map<String, Object>> steps, String tool, String label,
                         Map<String, Object> args, String message) throws Exception {
        Map<String, Object> step = baseStep(tool, label, args);
        step.put("summary", message);
        steps.add(step);
        return objectMapper.writeValueAsString(Map.of("error", message, "message", message));
    }

    private String statusText(String code) {
        if (code == null) {
            return "未知";
        }
        return switch (code) {
            case "pending" -> "待支付";
            case "paid" -> "已支付";
            case "ticketed" -> "已出票";
            case "completed" -> "已完成";
            case "cancelled" -> "已取消";
            case "refunded" -> "已退票";
            default -> code;
        };
    }

    private String couponStatus(String code) {
        if (code == null) {
            return "未知";
        }
        return switch (code) {
            case "unused" -> "可用";
            case "used" -> "已使用";
            case "expired" -> "已过期";
            case "locked" -> "锁定中";
            default -> code;
        };
    }

    private int intArg(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return value == null ? 0 : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
