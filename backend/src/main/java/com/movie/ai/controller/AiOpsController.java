package com.movie.ai.controller;

import com.movie.ai.service.AiOpsService;
import com.movie.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** AI 运营看板：对话量、token、工具分布、拦截与举报 */
@RestController
@RequestMapping("/api/ai/admin/ops")
@RequiredArgsConstructor
public class AiOpsController {

    private final AiOpsService aiOpsService;

    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() {
        return Result.success(aiOpsService.overview());
    }
}
