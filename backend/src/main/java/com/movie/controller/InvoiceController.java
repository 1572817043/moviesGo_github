package com.movie.controller;

import com.movie.common.Result;
import com.movie.entity.Invoice;
import com.movie.entity.User;
import com.movie.service.InvoiceService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 用户侧开票：按订单申请，查看自己的开票记录 */
@RestController
@RequestMapping("/api/invoices")
@RequiredArgsConstructor
public class InvoiceController {

    private final InvoiceService invoiceService;

    @PostMapping
    public Result<Invoice> apply(@RequestBody Map<String, Object> body, HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success("申请已提交", invoiceService.apply(user.getId(), body));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @GetMapping("/my")
    public Result<List<Invoice>> my(HttpSession session) {
        User user = current(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(invoiceService.myInvoices(user.getId()));
    }

    private User current(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        return user instanceof User u ? u : null;
    }
}
