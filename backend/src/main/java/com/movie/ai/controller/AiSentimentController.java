package com.movie.ai.controller;

import com.movie.ai.service.SentimentService;
import com.movie.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 影评情感统计（本地词典算法，不调用模型）。公开接口。
 */
@RestController
@RequestMapping("/api/ai/sentiment")
@RequiredArgsConstructor
public class AiSentimentController {

    private final SentimentService sentimentService;

    /** 全站对照：自实现算法与模型结论的差异，供论文实验取数 */
    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() {
        return Result.success(sentimentService.overview());
    }

    /** 单部影片：逐条判定、好评率、与星级的一致率 */
    @GetMapping("/{movieId}")
    public Result<Map<String, Object>> movie(@PathVariable Integer movieId,
                                             @RequestParam(defaultValue = "50") Integer limit) {
        try {
            return Result.success(sentimentService.analyzeMovie(movieId, limit));
        } catch (IllegalArgumentException e) {
            return Result.error(404, e.getMessage());
        }
    }
}
