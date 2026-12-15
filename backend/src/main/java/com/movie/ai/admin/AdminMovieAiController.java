package com.movie.ai.admin;

import com.movie.common.Result;
import com.movie.entity.User;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端 AI 上片接口。挂在 /api/admin/** 下，由 adminInterceptor 统一鉴权。
 * 聊天只生成草案；写库必须再调用 /commit，确保管理员看过预览。
 */
@RestController
@RequestMapping("/api/admin/movie-ai")
@RequiredArgsConstructor
public class AdminMovieAiController {

    private final AdminMovieAgentService agentService;
    private final AdminMovieCommitService commitService;
    private final TrailerJobService trailerJobs;
    private final AdminMovieDraftStore draftStore;

    @PostMapping("/chat")
    public Result<Map<String, Object>> chat(@RequestBody Map<String, Object> body, HttpSession session) {
        User admin = currentUser(session);
        if (admin == null) {
            return Result.error(401, "请先登录");
        }
        String message = str(body.get("message"));
        if (message.isBlank()) {
            return Result.error(400, "请先输入需求");
        }
        if (message.length() > 1000) {
            message = message.substring(0, 1000);
        }
        List<Map<String, String>> history = history(body.get("history"));
        try {
            return Result.success(agentService.chat(message, history, admin.getId()));
        } catch (Exception e) {
            return Result.error(500, "AI 上片助手暂时不可用，请稍后再试");
        }
    }

    @PostMapping("/commit")
    public Result<Map<String, Object>> commit(@RequestBody Map<String, Object> body, HttpSession session) {
        User admin = currentUser(session);
        if (admin == null) {
            return Result.error(401, "请先登录");
        }
        String token = str(body.get("token"));
        if (token.isBlank()) {
            return Result.error(400, "缺少草案编号，请重新生成预览");
        }
        BigDecimal price = null;
        Object rawPrice = body.get("price");
        if (rawPrice != null) {
            try {
                price = new BigDecimal(str(rawPrice));
            } catch (Exception ignored) {
                // 前端没传合法价格时按草案原价
            }
        }
        try {
            Map<String, Object> data = commitService.commit(token, admin.getId(), price);
            return Result.success("上架成功", data);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            return Result.error(500, "上架失败，请稍后重试");
        }
    }

    @GetMapping("/trailer/{jobId}")
    public Result<Map<String, Object>> trailer(@PathVariable String jobId) {
        TrailerJobService.Job job = trailerJobs.status(jobId);
        if (job == null) {
            return Result.error(404, "下载任务不存在或已过期");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", job.status());
        data.put("trailerPath", job.trailerPath());
        data.put("message", job.message());
        return Result.success(data);
    }

    @GetMapping("/draft/{token}")
    public Result<Map<String, Object>> draft(@PathVariable String token, HttpSession session) {
        User admin = currentUser(session);
        if (admin == null) {
            return Result.error(401, "请先登录");
        }
        AdminMovieDraftStore.Draft draft = draftStore.get(token, admin.getId());
        if (draft == null) {
            return Result.error(404, "草案不存在或已过期");
        }
        return Result.success(draftStore.view(draft, 8));
    }

    private User currentUser(HttpSession session) {
        Object value = session == null ? null : session.getAttribute("user");
        return value instanceof User user ? user : null;
    }

    private List<Map<String, String>> history(Object raw) {
        List<Map<String, String>> result = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return result;
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String role = str(map.get("role"));
            String content = str(map.get("content"));
            if (content.isBlank()) {
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("role", role);
            row.put("content", content);
            result.add(row);
        }
        return result;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
