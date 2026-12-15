package com.movie.ai.controller;

import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.compliance.AiContentGuard;
import com.movie.ai.service.AiChatLogService;
import com.movie.ai.service.AiComplianceService;
import com.movie.ai.service.AiQaService;
import com.movie.ai.service.AiRateLimiter;
import com.movie.common.Result;
import com.movie.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 规则问答。公开接口，前端客服悬浮窗直接调用。
 */
@RestController
@RequestMapping("/api/ai/qa")
@RequiredArgsConstructor
public class AiQaController {

    private final AiQaService qaService;
    private final AiChatLogService chatLog;
    private final AiRateLimiter rateLimiter;
    private final AiContentGuard contentGuard;
    private final AiComplianceService complianceService;

    /** 规则问答命中知识库后不再调模型，额度比购票助手宽松一些 */
    private static final int QA_LIMIT = 20;
    private static final long QA_WINDOW_MS = 60_000L;

    @PostMapping
    public Result<Map<String, Object>> ask(@RequestBody Map<String, String> body,
                                           HttpSession session,
                                           HttpServletRequest request) {
        String question = body.get("question");
        if (question == null || question.isBlank()) {
            return Result.error(400, "问题不能为空");
        }
        if (question.length() > AiCompliance.MAX_INPUT_CHARS) {
            return Result.error(400, "问题过长，请控制在 " + AiCompliance.MAX_INPUT_CHARS + " 字以内");
        }
        Object user = session == null ? null : session.getAttribute("user");
        Integer userId = user instanceof User u ? u.getId() : null;
        String hit = contentGuard.category(question);
        if (hit != null) {
            complianceService.logHit(userId, chatLog.sessionOf(userId, session), "input", hit, question);
            Map<String, Object> blocked = new java.util.LinkedHashMap<>();
            blocked.put("answer", AiCompliance.REFUSAL);
            blocked.put("blocked", true);
            blocked.put("aiGenerated", true);
            blocked.put("aiNotice", AiCompliance.LABEL);
            return Result.success(blocked);
        }
        String key = userId != null ? "u" + userId : "ip" + (request == null ? "unknown" : request.getRemoteAddr());

        long wait = rateLimiter.tryAcquire("qa:" + key, QA_LIMIT, QA_WINDOW_MS);
        if (wait > 0) {
            return Result.error(429, "提问有点频繁，请 " + wait + " 秒后再试");
        }
        String sid = chatLog.sessionOf(userId, session);
        try {
            Map<String, Object> res = qaService.ask(question.trim());
            String answer = String.valueOf(res.getOrDefault("answer", ""));
            String bad = contentGuard.category(answer);
            if (bad != null) {
                complianceService.logHit(userId, sid, "output", bad, answer);
                res.put("answer", AiCompliance.REFUSAL);
                res.put("blocked", true);
            }
            res.put("aiGenerated", true);
            res.put("aiNotice", AiCompliance.LABEL);
            chatLog.recordUser(sid, userId, question.trim());
            chatLog.recordAssistant(sid, userId, String.valueOf(res.get("answer")),
                    res.get("tokens") instanceof Number n ? n.intValue() : 0);
            return Result.success(res);
        } catch (IllegalStateException e) {
            return Result.error(503, e.getMessage());
        }
    }
}
