package com.movie.ai.controller;

import com.movie.ai.service.KbIngestService;
import com.movie.ai.service.KbSearchService;
import com.movie.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库维护：查看切片概况、重建索引。仅管理员可访问。
 */
@RestController
@RequestMapping("/api/ai/admin/kb")
@RequiredArgsConstructor
public class AiKbAdminController {

    private final KbIngestService ingestService;
    private final KbSearchService kbSearchService;

    @GetMapping
    public Result<Map<String, Object>> stats() {
        return Result.success(kbSearchService.stats());
    }

    @PostMapping("/reindex")
    public Result<Map<String, Object>> reindex() {
        try {
            return Result.success("重建完成", ingestService.ingest());
        } catch (Exception e) {
            return Result.error(500, "重建失败：" + e.getMessage());
        }
    }
}
