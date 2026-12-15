package com.movie.ai.controller;

import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.compliance.AiContentGuard;
import com.movie.ai.service.AiSummaryService;
import com.movie.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 影评聚合摘要。公开接口，详情页直接调用。
 */
@RestController
@RequestMapping("/api/ai/summary")
@RequiredArgsConstructor
public class AiSummaryController {

    private final AiSummaryService summaryService;
    private final AiContentGuard contentGuard;

    /**
     * @param refresh true 时忽略缓存，强制重新生成
     */
    @GetMapping("/{movieId}")
    public Result<Map<String, Object>> summary(@PathVariable Integer movieId,
                                               @RequestParam(defaultValue = "false") boolean refresh) {
        try {
            java.util.Map<String, Object> data = summaryService.getSummary(movieId, refresh);
            String text = String.valueOf(data.getOrDefault("summary", ""));
            if (contentGuard.violates(text)) {
                data.put("summary", AiCompliance.REFUSAL);
            }
            data.put("aiGenerated", true);
            data.put("aiNotice", AiCompliance.LABEL);
            return Result.success(data);
        } catch (IllegalArgumentException e) {
            return Result.error(404, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.error(503, e.getMessage());
        }
    }
}
