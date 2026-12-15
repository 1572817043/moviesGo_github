package com.movie.controller;

import com.movie.common.Result;
import com.movie.service.FamilyShowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 亲子场专题：日间动画/家庭片场次，支持五折儿童票 */
@RestController
@RequestMapping("/api/family")
@RequiredArgsConstructor
public class FamilyController {

    private final FamilyShowService familyShowService;

    @GetMapping("/showings")
    public Result<List<Map<String, Object>>> showings(@RequestParam(defaultValue = "7") Integer days) {
        return Result.success(familyShowService.listings(days == null ? 7 : days));
    }

    /** 选座页判断当前场次是否亲子场，并给出儿童票价 */
    @GetMapping("/check/{screeningId}")
    public Result<Map<String, Object>> check(@PathVariable Integer screeningId) {
        boolean family = familyShowService.isFamilyShow(screeningId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("family", family);
        data.put("childRatio", family ? new BigDecimal("0.5") : null);
        return Result.success(data);
    }
}
