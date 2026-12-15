package com.movie.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.movie.entity.Invoice;

import java.util.List;
import java.util.Map;

public interface InvoiceService extends IService<Invoice> {

    /** 用户申请开票：校验归属、状态与重复申请 */
    Invoice apply(Integer userId, Map<String, Object> body);

    List<Invoice> myInvoices(Integer userId);

    Page<Invoice> adminPage(int page, int size, String status);

    boolean issue(Integer id);
}
