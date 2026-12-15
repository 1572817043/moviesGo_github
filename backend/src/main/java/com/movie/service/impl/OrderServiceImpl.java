package com.movie.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.entity.User;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.UserMapper;
import com.movie.service.CouponService;
import com.movie.service.FamilyShowService;
import com.movie.service.MovieService;
import com.movie.service.NotificationService;
import com.movie.service.OrderService;
import com.movie.service.ScreeningService;
import com.movie.service.SeatValidator;
import com.movie.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl extends ServiceImpl<OrderMapper, Order> implements OrderService {

    public static final String STATUS_PAID = "paid";
    public static final String STATUS_CANCELLED = "cancelled";
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_TICKETED = "ticketed";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_REFUNDED = "refunded";
    private final ScreeningService screeningService;
    private final SeatValidator seatValidator;
    private final MovieService movieService;
    private final NotificationService notificationService;
    private final CouponService couponService;
    private final FamilyShowService familyShowService;
    private final UserMapper userMapper;
    private final UserService userService;
    @Override
    public Page<Order> pageMyOrders(Integer userId, int current, int size) {
        Page<Order> page = lambdaQuery()
                .eq(Order::getUserId, userId)
                .orderByDesc(Order::getCreateTime)
                .page(new Page<>(current, size));
        fillOrderDetails(page.getRecords());
        return page;
    }

    @Override
    public Page<Order> pageAdminOrders(int current, int size, String keyword, String status) {
        Page<Order> page = lambdaQuery()
                .eq(status != null && !status.isEmpty(), Order::getStatus, status)
                .orderByDesc(Order::getCreateTime)
                .page(new Page<>(current, size));
        
        fillOrderDetails(page.getRecords());
        
        // 内存中过滤keyword
        if (keyword != null && !keyword.trim().isEmpty()) {
            String lowerKeyword = keyword.toLowerCase().trim();
            List<Order> filtered = page.getRecords().stream()
                    .filter(o -> {
                        // 匹配订单号
                        if (String.valueOf(o.getId()).contains(keyword)) {
                            return true;
                        }
                        // 匹配电影名
                        if (o.getMovieTitle() != null && o.getMovieTitle().toLowerCase().contains(lowerKeyword)) {
                            return true;
                        }
                        // 匹配用户名
                        if (o.getUserName() != null && o.getUserName().toLowerCase().contains(lowerKeyword)) {
                            return true;
                        }
                        return false;
                    })
                    .collect(Collectors.toList());
            page.setRecords(filtered);
            page.setTotal(filtered.size());
        }
        
        return page;
    }

    @Override
    @Transactional
    public Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers) {
        return createOrder(userId, screeningId, seatNumbers, null);
    }

    @Override
    @Transactional
    public Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers, Integer userCouponId) {
        return createOrder(userId, screeningId, seatNumbers, userCouponId, 0);
    }

    @Override
    @Transactional
    public Order createOrder(Integer userId, Integer screeningId, List<String> seatNumbers,
                             Integer userCouponId, Integer childCount) {
        Screening screening = screeningService.getById(screeningId);
        if (screening == null) {
            throw new RuntimeException("场次不存在");
        }
        if (screening.getStartTime() != null && !screening.getStartTime().isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("该场次已开场，无法购票");
        }
        seatValidator.validate(screening.getHallNumber(), seatNumbers);
        if (screening.getRemainingSeats() < seatNumbers.size()) {
            throw new RuntimeException("剩余座位不足，仅剩" + screening.getRemainingSeats() + "个座位");
        }

        // 已占座位 = pending（待支付锁定）+ paid/ticketed（已售出）+ completed（已散场）。
        // 少挡一种状态就可能让同一座位被两个订单先后支付成功，就是实际超卖
        Set<String> occupied = lambdaQuery()
                .eq(Order::getScreeningId, screeningId)
                .in(Order::getStatus, STATUS_PENDING, STATUS_PAID, STATUS_TICKETED, STATUS_COMPLETED)
                .list()
                .stream()
                .flatMap(o -> Arrays.stream(o.getSeatNumber().split(",")))
                .map(String::trim)
                .collect(Collectors.toSet());

        for (String seat : seatNumbers) {
            if (occupied.contains(seat.trim())) {
                throw new RuntimeException("座位 " + seat.trim() + " 已被占用");
            }
        }

        Movie movie = movieService.getById(screening.getMovieId());
        BigDecimal unitPrice = screening.getPrice() != null ? screening.getPrice() : movie.getPrice();
        int children = childCount == null ? 0 : Math.max(0, Math.min(childCount, seatNumbers.size()));
        if (children > 0 && !familyShowService.isFamilyShow(screeningId)) {
            throw new IllegalArgumentException("儿童票仅限亲子场购买，请选择 10:00–18:00 的动画/家庭场次");
        }
        // 儿童票五折，其余按成人价
        BigDecimal childUnit = familyShowService.childPrice(unitPrice);
        BigDecimal subtotal = unitPrice.multiply(new BigDecimal(seatNumbers.size() - children))
                .add(childUnit.multiply(new BigDecimal(children)))
                .setScale(2, RoundingMode.HALF_UP);

        // 会员折扣（银卡 95 折、金卡 9 折），再叠加优惠券
        User user = userMapper.selectById(userId);
        double rate = memberRate(user);
        BigDecimal memberDiscount = subtotal.multiply(BigDecimal.valueOf(1 - rate))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal afterMember = subtotal.subtract(memberDiscount);
        BigDecimal couponDiscount = couponService.discount(userId, userCouponId, afterMember);
        BigDecimal totalPrice = afterMember.subtract(couponDiscount).max(BigDecimal.ZERO);

        boolean updated = screeningService.lambdaUpdate()
                .eq(Screening::getId, screeningId)
                .eq(Screening::getVersion, screening.getVersion())
                .set(Screening::getRemainingSeats, screening.getRemainingSeats() - seatNumbers.size())
                .set(Screening::getVersion, screening.getVersion() + 1)
                .update();
        if (!updated) {
            throw new RuntimeException("系统繁忙，请重试");
        }

        Order order = new Order();
        order.setUserId(userId);
        order.setMovieId(screening.getMovieId());
        order.setScreeningId(screeningId);
        order.setSeatNumber(String.join(",", seatNumbers));
        order.setTotalPrice(totalPrice);
        order.setDiscountAmount(memberDiscount.add(couponDiscount));
        order.setCouponId(couponDiscount.signum() > 0 ? userCouponId : null);
        order.setChildCount(children);
        order.setStatus(STATUS_PENDING);
        order.setVersion(1);
        order.setCreateTime(LocalDateTime.now());
        save(order);
        if (order.getCouponId() != null) {
            couponService.markUsed(order.getCouponId(), order.getId());
        }
        return order;
    }

    /** 会员等级对应折扣：gold 9 折、silver 95 折、其余原价 */
    private double memberRate(User user) {
        if (user == null || user.getMemberLevel() == null) {
            return 1.0;
        }
        return switch (user.getMemberLevel()) {
            case "gold" -> 0.90;
            case "silver" -> 0.95;
            default -> 1.0;
        };
    }

    @Override
    @Transactional
    public void cancelOrder(Integer orderId, Integer userId) {
        Order order = getById(orderId);
        if (order == null) {
            throw new RuntimeException("订单不存在");
        }
        // 只有未支付订单能直接取消；已支付/已出票必须走退票（要按时间收手续费）
        if (!STATUS_PENDING.equals(order.getStatus())) {
            throw new RuntimeException("已支付订单请使用退票功能");
        }
        if (!order.getUserId().equals(userId)) {
            throw new RuntimeException("无权操作他人订单");
        }

        Screening screening = screeningService.getById(order.getScreeningId());
        if (screening == null) {
            throw new RuntimeException("关联场次不存在");
        }
        if (screening.getStartTime().isBefore(LocalDateTime.now())) {
            throw new RuntimeException("放映已开始，无法取消");
        }

        int seatCount = order.getSeatNumber().split(",").length;

        boolean updated = screeningService.lambdaUpdate()
                .eq(Screening::getId, screening.getId())
                .eq(Screening::getVersion, screening.getVersion())
                .set(Screening::getRemainingSeats, screening.getRemainingSeats() + seatCount)
                .set(Screening::getVersion, screening.getVersion() + 1)
                .update();
        if (!updated) {
            throw new RuntimeException("系统繁忙，取消订单失败，请重试");
        }

        order.setStatus(STATUS_CANCELLED);
        order.setCancelTime(LocalDateTime.now());
        updateById(order);
        couponService.release(order.getCouponId(), orderId);
    }

    @Override
    public Map<String, Object> refundInfo(Integer orderId, Integer userId) {
        Order order = refundableOrder(orderId, userId);
        return refundQuote(order, screeningService.getById(order.getScreeningId()));
    }
    @Override
    @Transactional
    public Map<String, Object> refundOrder(Integer orderId, Integer userId) {
        Order order = refundableOrder(orderId, userId);
        Screening screening = screeningService.getById(order.getScreeningId());
        Map<String, Object> quote = refundQuote(order, screening);
        if (!Boolean.TRUE.equals(quote.get("refundable"))) {
            throw new IllegalStateException(String.valueOf(quote.get("message")));
        }
        BigDecimal fee = (BigDecimal) quote.get("refundFee");
        BigDecimal amount = (BigDecimal) quote.get("refundAmount");

        int seatCount = order.getSeatNumber().split(",").length;
        boolean updated = screeningService.lambdaUpdate()
                .eq(Screening::getId, screening.getId())
                .eq(Screening::getVersion, screening.getVersion())
                .set(Screening::getRemainingSeats, screening.getRemainingSeats() + seatCount)
                .set(Screening::getVersion, screening.getVersion() + 1)
                .update();
        if (!updated) {
            throw new RuntimeException("系统繁忙，退票失败，请重试");
        }

        order.setStatus(STATUS_REFUNDED);
        order.setRefundFee(fee);
        order.setRefundAmount(amount);
        order.setRefundTime(LocalDateTime.now());
        updateById(order);
        couponService.release(order.getCouponId(), orderId);
        deductSpent(order.getUserId(), amount);
        notificationService.push(order.getUserId(), "refund", "退票成功",
                "订单 #" + orderId + " 已退票，手续费 ¥" + fee + "，退款 ¥" + amount + " 将原路退回。",
                "/account/orders");
        return new LinkedHashMap<>(quote);
    }

    /** 退票后扣回累计消费，并同步会员等级，避免“退了款还按原金额算等级” */
    private void deductSpent(Integer userId, BigDecimal refundAmount) {
        if (userId == null || refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return;
        }
        BigDecimal spent = user.getTotalSpent() == null ? BigDecimal.ZERO : user.getTotalSpent();
        spent = spent.subtract(refundAmount).max(BigDecimal.ZERO);
        String level = spent.compareTo(new BigDecimal("3000")) >= 0 ? "gold"
                : spent.compareTo(new BigDecimal("1000")) >= 0 ? "silver" : "normal";
        user.setTotalSpent(spent);
        user.setMemberLevel(level);
        userMapper.updateById(user);
    }

    private Order refundableOrder(Integer orderId, Integer userId) {
        Order order = getById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new IllegalArgumentException("无权操作他人订单");
        }
        if (!STATUS_PAID.equals(order.getStatus()) && !STATUS_TICKETED.equals(order.getStatus())) {
            throw new IllegalStateException("该订单状态不可退票");
        }
        // 与条款一致：改签后的订单不再支持退票
        if (order.getChangeCount() != null && order.getChangeCount() > 0) {
            throw new IllegalStateException("该订单已改签，按规则不再支持退票");
        }
        return order;
    }

    /** 按开场时间分档：24 小时以上免手续费，2–24 小时 10%，30 分钟–2 小时 30%，30 分钟内不可退 */
    private Map<String, Object> refundQuote(Order order, Screening screening) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.getId());
        BigDecimal total = order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice();
        data.put("totalPrice", total);
        if (screening == null || screening.getStartTime() == null) {
            data.put("refundable", false);
            data.put("message", "关联场次不存在");
            data.put("refundFee", BigDecimal.ZERO);
            data.put("refundAmount", total);
            return data;
        }

        long minutes = Duration.between(LocalDateTime.now(), screening.getStartTime()).toMinutes();
        double rate = -1;
        String policy;
        if (minutes <= 0) {
            policy = "放映已开始，无法退票";
        } else if (minutes < 30) {
            policy = "开场前 30 分钟内不支持退票";
        } else if (minutes < 120) {
            rate = 0.30;
            policy = "开场前 30 分钟至 2 小时，收取票面价 30% 手续费";
        } else if (minutes < 1440) {
            rate = 0.10;
            policy = "开场前 2 至 24 小时，收取票面价 10% 手续费";
        } else {
            rate = 0;
            policy = "开场前 24 小时以上，免手续费";
        }

        BigDecimal fee = rate < 0 ? BigDecimal.ZERO
                : total.multiply(BigDecimal.valueOf(rate)).setScale(2, RoundingMode.HALF_UP);
        data.put("refundable", rate >= 0);
        data.put("message", policy);
        data.put("refundFee", fee);
        data.put("refundAmount", total.subtract(fee));
        data.put("minutesToStart", minutes);
        data.put("showTime", screening.getStartTime());
        return data;
    }

    private void fillOrderDetails(List<Order> orders) {
        if (orders.isEmpty()) {
            return;
        }
        // 批量查询：收集所有movieId/screeningId/userId，一次性查询
        Set<Integer> movieIds = orders.stream().map(Order::getMovieId).collect(Collectors.toSet());
        Set<Integer> screeningIds = orders.stream().map(Order::getScreeningId).collect(Collectors.toSet());
        Set<Integer> userIds = orders.stream().map(Order::getUserId).collect(Collectors.toSet());

        Map<Integer, Movie> movieMap = movieService.listByIds(movieIds).stream()
                .collect(Collectors.toMap(Movie::getId, m -> m));
        Map<Integer, Screening> screeningMap = screeningService.listByIds(screeningIds).stream()
                .collect(Collectors.toMap(Screening::getId, s -> s));
        Map<Integer, com.movie.entity.User> userMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(com.movie.entity.User::getId, u -> u));

        for (Order order : orders) {
            Movie movie = movieMap.get(order.getMovieId());
            if (movie != null) {
                order.setMovieTitle(movie.getTitle());
            }
            Screening screening = screeningMap.get(order.getScreeningId());
            if (screening != null) {
                order.setHallNumber(screening.getHallNumber());
                order.setShowTime(screening.getStartTime());
            }
            com.movie.entity.User user = userMap.get(order.getUserId());
            if (user != null) {
                order.setUserName(user.getName());
            }
        }
    }
}
