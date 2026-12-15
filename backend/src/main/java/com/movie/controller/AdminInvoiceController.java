package com.movie.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.movie.common.Result;
import com.movie.entity.Invoice;
import com.movie.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 管理端开票队列：查看申请、标记已开具 */
@RestController
@RequestMapping("/api/admin/invoices")
@RequiredArgsConstructor
public class AdminInvoiceController {

    private final InvoiceService invoiceService;

    @GetMapping
    public Result<Page<Invoice>> list(@RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "10") int size,
                                      @RequestParam(required = false) String status) {
        return Result.success(invoiceService.adminPage(page, size, status));
    }

    @PutMapping("/{id}/issue")
    public Result<Map<String, Object>> issue(@PathVariable Integer id) {
        boolean ok = invoiceService.issue(id);
        if (!ok) {
            return Result.error(400, "发票不存在或已开具");
        }
        return Result.success("已标记为已开具", Map.of("id", id));
    }
}
