package com.movie.ai.controller;

import com.movie.ai.entity.AiProviderConfig;
import com.movie.ai.service.AiConfigAdminService;
import com.movie.ai.service.AiProviderPool;
import com.movie.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 模型接入配置管理。仅管理员可访问（WebMvcConfig 的 adminInterceptor 拦截 /api/ai/admin/**）。
 */
@RestController
@RequestMapping("/api/ai/admin/configs")
@RequiredArgsConstructor
public class AiAdminController {

    private final AiConfigAdminService configService;
    private final AiProviderPool providerPool;

    @GetMapping
    public Result<List<Map<String, Object>>> list() {
        return Result.success(configService.list());
    }

    /** 当前实际使用哪家、各家熔断状态、今日兜底次数 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(providerPool.overview());
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Integer id) {
        Map<String, Object> view = configService.detail(id);
        return view == null ? Result.error(404, "配置不存在") : Result.success(view);
    }

    @PostMapping
    public Result<Map<String, Object>> create(@RequestBody AiProviderConfig body) {
        try {
            return Result.success("创建成功", configService.create(body));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @PutMapping("/{id}")
    public Result<Map<String, Object>> update(@PathVariable Integer id, @RequestBody AiProviderConfig body) {
        try {
            Map<String, Object> view = configService.update(id, body);
            return view == null ? Result.error(404, "配置不存在") : Result.success("更新成功", view);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id) {
        configService.delete(id);
        return Result.success(null);
    }

    /** 连通性测试：返回是否可用、耗时、模型回复、token 用量 */
    @PostMapping("/{id}/test")
    public Result<Map<String, Object>> test(@PathVariable Integer id) {
        Map<String, Object> res = configService.test(id);
        return res == null ? Result.error(404, "配置不存在") : Result.success(res);
    }
}
