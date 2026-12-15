package com.movie.ai.controller;

import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.compliance.AiContentGuard;
import com.movie.ai.service.AgentSessionMemory;
import com.movie.ai.service.AiAgentService;
import com.movie.ai.service.AiComplianceService;
import com.movie.ai.service.AiChatLogService;
import com.movie.ai.service.AiPurchaseService;
import com.movie.ai.service.AiRateLimiter;
import com.movie.ai.service.AiSeatService;
import com.movie.common.Result;
import com.movie.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 购票助手：自然语言 → 工具查询 → 基于真实数据回答；确认后由用户点按钮下单。
 */
@RestController
@RequestMapping("/api/ai/agent")
@RequiredArgsConstructor
public class AiAgentController {

    private final AiAgentService agentService;
    private final AiPurchaseService purchaseService;
    private final AiSeatService seatService;
    private final AiChatLogService chatLog;
    private final AiRateLimiter rateLimiter;
    private final AiContentGuard contentGuard;
    private final AiComplianceService complianceService;
    private final AgentSessionMemory sessionMemory;

    /** 单个用户每分钟最多提问次数，超过后提示稍后再试 */
    private static final int CHAT_LIMIT = 12;
    private static final long CHAT_WINDOW_MS = 60_000L;

    /** 流式回答用独立线程池，避免占用 Tomcat 请求线程 */
    private final ExecutorService streamExecutor = Executors.newCachedThreadPool();

    @jakarta.annotation.PreDestroy
    public void shutdownExecutor() {
        streamExecutor.shutdownNow();
    }

    @PostMapping("/chat")
    public Result<Map<String, Object>> chat(@RequestBody Map<String, Object> body,
                                            HttpSession session,
                                            HttpServletRequest request) {
        String message = message(body);
        if (message.isBlank()) {
            return Result.error(400, "请输入内容");
        }
        if (message.length() > AiCompliance.MAX_INPUT_CHARS) {
            return Result.error(400, "内容过长，请控制在 " + AiCompliance.MAX_INPUT_CHARS + " 字以内");
        }
        String hit = contentGuard.category(message);
        if (hit != null) {
            complianceService.logHit(userId(session), chatLog.sessionOf(userId(session), session), "input", hit, message);
            Map<String, Object> blocked = new LinkedHashMap<>();
            blocked.put("answer", AiCompliance.REFUSAL);
            blocked.put("blocked", true);
            blocked.put("aiGenerated", true);
            blocked.put("aiNotice", AiCompliance.LABEL);
            return Result.success(blocked);
        }
        long wait = rateLimiter.tryAcquire("chat:" + clientKey(session, request), CHAT_LIMIT, CHAT_WINDOW_MS);
        if (wait > 0) {
            return Result.error(429, "问得有点快，请 " + wait + " 秒后再试");
        }
        Integer userId = userId(session);
        String sid = resolveSession(body, userId, session);
        try {
            Map<String, Object> res = agentService.chat(message, history(body), userId, sid, null);
            chatLog.recordUser(sid, userId, message);
            chatLog.recordSteps(sid, userId, res.get("steps"));
            chatLog.recordAssistant(sid, userId, String.valueOf(res.get("answer")), asInt(res.get("tokens")));
            String answer = String.valueOf(res.getOrDefault("answer", ""));
            String bad = contentGuard.category(answer);
            if (bad != null) {
                complianceService.logHit(userId, sid, "output", bad, answer);
                res.put("answer", AiCompliance.REFUSAL);
                res.put("blocked", true);
            }
            Map<String, Object> out = new LinkedHashMap<>(res);
            out.put("sessionId", sid);
            out.put("aiGenerated", true);
            out.put("aiNotice", AiCompliance.LABEL);
            return Result.success(out);
        } catch (IllegalStateException e) {
            return Result.error(503, e.getMessage());
        }
    }

    /**
     * 流式回答：事件依次为 step（工具步骤）、delta（增量文本）、reset、meta、done。
     * 前端用 fetch 读流即可，不需要 WebSocket。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody Map<String, Object> body,
                                 HttpSession session,
                                 HttpServletRequest request) {
        SseEmitter emitter = new SseEmitter(180_000L);
        String message = message(body);
        if (message.isBlank() || message.length() > AiCompliance.MAX_INPUT_CHARS) {
            push(emitter, "error", Map.of("message", message.isBlank() ? "请输入内容" : "内容过长"));
            emitter.complete();
            return emitter;
        }
        String hit = contentGuard.category(message);
        if (hit != null) {
            complianceService.logHit(userId(session), chatLog.sessionOf(userId(session), session), "input", hit, message);
            push(emitter, "delta", Map.of("text", AiCompliance.REFUSAL));
            push(emitter, "meta", Map.of("blocked", true, "aiGenerated", true, "aiNotice", AiCompliance.LABEL));
            push(emitter, "done", Map.of("answer", AiCompliance.REFUSAL));
            emitter.complete();
            return emitter;
        }
        long wait = rateLimiter.tryAcquire("chat:" + clientKey(session, request), CHAT_LIMIT, CHAT_WINDOW_MS);
        if (wait > 0) {
            push(emitter, "error", Map.of("message", "问得有点快，请 " + wait + " 秒后再试"));
            emitter.complete();
            return emitter;
        }
        List<Map<String, String>> history = history(body);
        Integer userId = userId(session);
        String sid = resolveSession(body, userId, session);

        // 模型首轮要三四秒才返回，先推一条「理解」步骤，界面不必干等
        push(emitter, "step", intentStep(message));

        streamExecutor.execute(() -> {
            try {
                Map<String, Object> result = agentService.chat(message, history, userId, sid, new AiAgentService.Listener() {
                    @Override
                    public void onStep(Map<String, Object> step) {
                        push(emitter, "step", step);
                    }

                    @Override
                    public void onDelta(String text) {
                        push(emitter, "delta", Map.of("text", text));
                    }

                    @Override
                    public void onReset() {
                        push(emitter, "reset", Map.of());
                    }
                });

                chatLog.recordUser(sid, userId, message);
                chatLog.recordSteps(sid, userId, result.get("steps"));
                chatLog.recordAssistant(sid, userId, String.valueOf(result.get("answer")), asInt(result.get("tokens")));

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("steps", result.get("steps"));
                meta.put("rounds", result.get("rounds"));
                if (result.containsKey("options")) {
                    meta.put("options", result.get("options"));
                }
                if (result.containsKey("movies")) {
                    meta.put("movies", result.get("movies"));
                }
                if (result.containsKey("draft")) {
                    meta.put("draft", result.get("draft"));
                }
                if (result.containsKey("followUps")) {
                    meta.put("followUps", result.get("followUps"));
                }
                String answer = String.valueOf(result.getOrDefault("answer", ""));
                String bad = contentGuard.category(answer);
                if (bad != null) {
                    complianceService.logHit(userId, sid, "output", bad, answer);
                    answer = AiCompliance.REFUSAL;
                    result.put("answer", answer);
                    push(emitter, "reset", Map.of());
                    push(emitter, "delta", Map.of("text", answer));
                }
                meta.put("sessionId", sid);
                meta.put("aiGenerated", true);
                meta.put("aiNotice", AiCompliance.LABEL);
                push(emitter, "meta", meta);
                push(emitter, "done", Map.of("answer", answer));
                emitter.complete();
            } catch (Exception e) {
                push(emitter, "error", Map.of("message",
                        e.getMessage() == null ? "服务异常，请稍后再试" : e.getMessage()));
                emitter.complete();
            }
        });
        return emitter;
    }

    /** 会话回放：按会话号取最近的对话记录，供排查与演示 */
    @GetMapping("/history")
    public Result<Map<String, Object>> history(@RequestParam String sessionId,
                                               @RequestParam(defaultValue = "20") Integer limit,
                                               HttpSession session) {
        if (userId(session) == null) {
            return Result.error(401, "请先登录");
        }
        List<Map<String, String>> rows = chatLog.history(chatLog.sanitize(sessionId), userId(session), limit);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionId", sessionId);
        data.put("count", rows.size());
        data.put("messages", rows);
        return Result.success(data);
    }

    /** 删除自己的对话记录（个人信息删除权，窗口期 6 个月内的数据） */
    @DeleteMapping("/history")
    public Result<Map<String, Object>> deleteHistory(@RequestParam String sessionId, HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        int n = chatLog.deleteSession(sessionId, userId);
        if (n == 0) {
            return Result.error(403, "无权删除该会话，或会话号不正确");
        }
        // 记录删了，实体记忆也要清，否则助手仍能引用已删除的对话内容
        sessionMemory.clear(chatLog.sanitize(sessionId));
        return Result.success("已删除 " + n + " 条记录", Map.of("deleted", n));
    }

    /** 聊天内座位图：行列、每个座位状态、以及按偏好推荐的座位 */
    @GetMapping("/seatmap/{screeningId}")
    public Result<Map<String, Object>> seatMap(@PathVariable Integer screeningId,
                                               @RequestParam(defaultValue = "2") Integer count,
                                               @RequestParam(required = false) String zone) {
        Map<String, Object> map = seatService.seatMapById(screeningId, count, zone);
        if (map == null) {
            return Result.error(404, "场次不存在");
        }
        return Result.success(map);
    }

    /**
     * 确认下单：由用户在确认面板点击触发，生成待支付订单，座位自动分配。
     */
    @PostMapping("/order")
    public Result<Map<String, Object>> createOrder(@RequestBody Map<String, Object> body, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Result.error(401, "请先登录后再下单");
        }

        Integer screeningId = parseInt(body.get("screeningId"));
        Integer count = parseInt(body.get("count"));
        String zone = body.get("zone") == null ? null : String.valueOf(body.get("zone"));
        if (screeningId == null || screeningId <= 0) {
            return Result.error(400, "场次参数缺失");
        }

        try {
            return Result.success("已加入订单，请前往我的订单完成支付",
                    purchaseService.createOrder(user.getId(), screeningId, count, zone));
        } catch (IllegalStateException e) {
            return Result.error(401, e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (RuntimeException e) {
            return Result.error(500, e.getMessage());
        }
    }

    /** 首帧进度：能从问题里认出片名和时间就直接说，认不出给一句通用提示，不假装已经查到了结果 */
    private Map<String, Object> intentStep(String message) {
        String text = "正在理解你的问题";
        Matcher movie = Pattern.compile("《([^》]{1,30})》").matcher(message);
        if (movie.find()) {
            text = "识别到影片《" + movie.group(1).trim() + "》，准备检索";
        }
        Matcher day = Pattern.compile("(今天|明天|后天|大后天)").matcher(message);
        if (day.find()) {
            text += "（时间指向" + day.group(1) + "）";
        }
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "__think");
        step.put("label", "理解");
        step.put("summary", text + "…");
        return step;
    }

    /** 登录用户按 ID 限流，访客按来源 IP */
    private String clientKey(HttpSession session, HttpServletRequest request) {
        Integer id = userId(session);
        if (id != null) {
            return "u" + id;
        }
        String ip = request == null ? null : request.getRemoteAddr();
        return "ip" + (ip == null ? "unknown" : ip);
    }

    private Integer userId(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        return user instanceof User u ? u.getId() : null;
    }

    private Integer asInt(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return value == null ? 0 : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 优先使用前端带来的会话号（必须属于当前用户），否则退回按天归档 */
    private String resolveSession(Map<String, Object> body, Integer userId, HttpSession session) {
        Object raw = body.get("conversationId");
        String candidate = raw == null ? null : chatLog.sanitize(String.valueOf(raw));
        if (candidate != null && userId != null && candidate.startsWith("u" + userId + "-")) {
            return candidate;
        }
        return chatLog.sessionOf(userId, session);
    }

    private String message(Map<String, Object> body) {
        return body.get("message") == null ? "" : String.valueOf(body.get("message")).trim();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, String>> history(Map<String, Object> body) {
        return body.get("history") instanceof List
                ? (List<Map<String, String>>) body.get("history")
                : List.of();
    }

    private void push(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (Exception ignored) {
            // 客户端已断开，忽略即可
        }
    }

    private Integer parseInt(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
