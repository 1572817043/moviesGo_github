package com.movie.service;

import java.util.List;
import java.util.Map;

/** 改签：同影片换场次，开场前 2 小时以上、每单一次，多退少补 */
public interface OrderChangeService {

    /** 可改签场次与差价（差价 = 新场票价 × 张数 − 原订单实付） */
    List<Map<String, Object>> options(Integer orderId, Integer userId);

    /**
     * 执行改签：回补旧场座位、占用新场座位、更新订单场次与金额。
     * 需补差价时订单转 pending，补款后重新出票；降价则记录退款金额。
     */
    Map<String, Object> change(Integer orderId, Integer userId, Integer newScreeningId);
}
