package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.movie.entity.Invoice;
import com.movie.entity.Movie;
import com.movie.entity.Order;
import com.movie.entity.User;
import com.movie.mapper.InvoiceMapper;
import com.movie.mapper.MovieMapper;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.UserMapper;
import com.movie.service.InvoiceService;
import com.movie.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 发票：用户按订单申请，管理员开具；一张订单只能开一次 */
@Service
@RequiredArgsConstructor
public class InvoiceServiceImpl extends ServiceImpl<InvoiceMapper, Invoice> implements InvoiceService {

    private final OrderMapper orderMapper;
    private final MovieMapper movieMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;

    @Override
    @Transactional
    public Invoice apply(Integer userId, Map<String, Object> body) {
        Integer orderId = intArg(body.get("orderId"));
        Order order = orderId <= 0 ? null : orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new IllegalArgumentException("只能为自己的订单开票");
        }
        String status = order.getStatus() == null ? "" : order.getStatus();
        if (!List.of("paid", "ticketed", "completed").contains(status)) {
            throw new IllegalStateException("该订单当前状态不可开票");
        }
        Long exists = count(Wrappers.<Invoice>lambdaQuery().eq(Invoice::getOrderId, orderId));
        if (exists != null && exists > 0) {
            throw new IllegalStateException("该订单已申请过发票");
        }

        String titleType = "company".equals(str(body.get("titleType"))) ? "company" : "personal";
        String title = str(body.get("title"));
        if (title.isBlank()) {
            throw new IllegalArgumentException("请填写发票抬头");
        }
        String taxNo = str(body.get("taxNo"));
        if ("company".equals(titleType) && taxNo.isBlank()) {
            throw new IllegalArgumentException("单位抬头请填写纳税人识别号");
        }

        Invoice invoice = new Invoice();
        invoice.setOrderId(orderId);
        invoice.setUserId(userId);
        invoice.setTitleType(titleType);
        invoice.setTitle(title);
        invoice.setTaxNo(taxNo);
        invoice.setEmail(str(body.get("email")));
        invoice.setAmount(order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice());
        invoice.setStatus("pending");
        invoice.setCreateTime(LocalDateTime.now());
        save(invoice);

        notificationService.push(userId, "invoice", "发票申请已提交",
                "订单 #" + orderId + " 的发票申请已收到，开具后可在订单页查看。", "/account/orders");
        return invoice;
    }

    @Override
    public List<Invoice> myInvoices(Integer userId) {
        List<Invoice> list = list(Wrappers.<Invoice>lambdaQuery()
                .eq(Invoice::getUserId, userId)
                .orderByDesc(Invoice::getCreateTime));
        for (Invoice invoice : list) {
            Order order = orderMapper.selectById(invoice.getOrderId());
            Movie movie = order == null ? null : movieMapper.selectById(order.getMovieId());
            invoice.setMovieTitle(movie == null ? "订单 #" + invoice.getOrderId() : movie.getTitle());
        }
        return list;
    }

    @Override
    public Page<Invoice> adminPage(int page, int size, String status) {
        Page<Invoice> result = page(new Page<>(page, size), Wrappers.<Invoice>lambdaQuery()
                .eq(status != null && !status.isBlank(), Invoice::getStatus, status)
                .orderByAsc(Invoice::getStatus)
                .orderByDesc(Invoice::getCreateTime));
        for (Invoice invoice : result.getRecords()) {
            User user = userMapper.selectById(invoice.getUserId());
            invoice.setUserName(user == null ? "" : user.getName());
            Order order = orderMapper.selectById(invoice.getOrderId());
            Movie movie = order == null ? null : movieMapper.selectById(order.getMovieId());
            invoice.setMovieTitle(movie == null ? "" : movie.getTitle());
        }
        return result;
    }

    @Override
    @Transactional
    public boolean issue(Integer id) {
        Invoice invoice = getById(id);
        if (invoice == null || "issued".equals(invoice.getStatus())) {
            return false;
        }
        invoice.setStatus("issued");
        invoice.setIssuedAt(LocalDateTime.now());
        updateById(invoice);
        notificationService.push(invoice.getUserId(), "invoice", "发票已开具",
                "订单 #" + invoice.getOrderId() + " 的电子发票已开具，金额 ¥" + invoice.getAmount() + "。",
                "/account/orders");
        return true;
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Integer intArg(Object value) {
        try {
            return value == null ? 0 : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
