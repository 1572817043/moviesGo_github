package com.movie.service;

import java.util.List;
import java.util.Map;

/** 亲子场：动画/家庭/儿童类型影片的日间场次，支持儿童票 */
public interface FamilyShowService {

    /** 未来 N 天的亲子场，按影片分组 */
    List<Map<String, Object>> listings(int days);

    /** 某场次是否亲子场（儿童票仅亲子场可买） */
    boolean isFamilyShow(Integer screeningId);

    /** 儿童票单价：成人价五折 */
    java.math.BigDecimal childPrice(java.math.BigDecimal adultPrice);
}
