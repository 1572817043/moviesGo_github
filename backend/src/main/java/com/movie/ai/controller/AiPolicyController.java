package com.movie.ai.controller;

import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.entity.AiReport;
import com.movie.ai.service.AiComplianceService;
import com.movie.ai.service.AiRateLimiter;
import com.movie.common.Result;
import com.movie.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 服务说明与投诉举报入口。
 *
 * 依据《生成式人工智能服务管理暂行办法》第 10、11、15 条：
 * 公开适用人群/用途、说明个人信息处理方式、提供便捷投诉举报入口。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiPolicyController {

    private final AiComplianceService complianceService;
    private final AiRateLimiter rateLimiter;

    @GetMapping("/policy")
    public Result<Map<String, Object>> policy() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("serviceName", "Moviego AI 观影助手");
        data.put("provider", "DeepSeek（模型服务）");
        data.put("purpose", "影片推荐、购票咨询、规则问答、影评摘要");
        data.put("audience", "16 周岁以上用户；未成年人应在监护人指导下使用");
        data.put("label", AiCompliance.LABEL);
        data.put("badge", AiCompliance.BADGE);
        data.put("limitations", List.of(
                "生成内容可能存在偏差或过时，请以影院实际排片与订单页为准",
                "AI 不代替人工客服，涉及退款、发票等以人工处理结果为准"));

        Map<String, Object> privacy = new LinkedHashMap<>();
        privacy.put("stored", List.of("提问内容", "回答内容", "工具调用步骤", "token 用量"));
        privacy.put("masked", true);
        privacy.put("maskedFields", List.of("手机号", "身份证号", "邮箱", "银行卡号"));
        privacy.put("retentionDays", AiCompliance.RETENTION_DAYS);
        privacy.put("retentionNote", "依法留存不少于 6 个月，到期自动清理");
        privacy.put("rights", List.of("查询自己的对话记录", "删除自己的对话记录"));
        privacy.put("deleteApi", "DELETE /api/ai/agent/history?sessionId=");
        data.put("privacy", privacy);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("channel", "POST /api/ai/report");
        report.put("types", List.of("内容违规", "回答错误", "隐私问题", "其他"));
        report.put("sla", "3 个工作日内处理");
        data.put("report", report);
        data.put("maxInputChars", AiCompliance.MAX_INPUT_CHARS);
        return Result.success(data);
    }

    @PostMapping("/report")
    public Result<Map<String, Object>> report(@RequestBody Map<String, String> body,
                                              HttpSession session,
                                              HttpServletRequest request) {
        String content = body.get("content");
        if (content == null || content.isBlank() || content.length() < 5) {
            return Result.error(400, "请描述具体问题（至少 5 个字）");
        }
        if (content.length() > 1000) {
            return Result.error(400, "内容过长，请控制在 1000 字以内");
        }
        String ip = request == null ? "unknown" : request.getRemoteAddr();
        long wait = rateLimiter.tryAcquire("report:" + ip, 5, 60_000L);
        if (wait > 0) {
            return Result.error(429, "提交过于频繁，请稍后再试");
        }
        Object u = session == null ? null : session.getAttribute("user");
        Integer userId = u instanceof User user ? user.getId() : null;
        AiReport saved = complianceService.submit(userId, body.get("type"), content, body.get("contact"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", saved.getId());
        data.put("status", saved.getStatus());
        data.put("sla", "3 个工作日内处理");
        return Result.success("已收到，我们会尽快处理", data);
    }

    @GetMapping("/report/my")
    public Result<List<AiReport>> myReports(HttpSession session) {
        Object u = session == null ? null : session.getAttribute("user");
        if (!(u instanceof User user)) {
            return Result.error(401, "请先登录");
        }
        return Result.success(complianceService.listMine(user.getId()));
    }

    /** 管理端：待处理举报列表 */
    @GetMapping("/admin/reports")
    public Result<List<AiReport>> adminReports() {
        return Result.success(complianceService.listAll());
    }

    @PutMapping("/admin/reports/{id}")
    public Result<Void> handle(@PathVariable Integer id, @RequestBody Map<String, String> body) {
        complianceService.handle(id, body.getOrDefault("status", "handled"));
        return Result.success("已更新", null);
    }
}
