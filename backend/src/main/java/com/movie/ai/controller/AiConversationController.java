package com.movie.ai.controller;

import com.movie.ai.service.AiChatLogService;
import com.movie.ai.service.AiConversationService;
import com.movie.common.Result;
import com.movie.entity.User;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * AI 持久会话：会话索引在 ai_conversation，消息正文在 ai_chat_message。
 * 所有接口都按登录用户隔离。
 */
@RestController
@RequestMapping("/api/ai/conversations")
@RequiredArgsConstructor
public class AiConversationController {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AiConversationService conversationService;
    private final AiChatLogService chatLog;

    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                  HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(conversationService.list(userId, keyword));
    }

    /** 新建会话：只发号不落库；发出第一条消息时才写入索引，避免产生一堆空会话 */
    @PostMapping
    public Result<Map<String, String>> create(HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        String sid = "u" + userId + "-c" + LocalDateTime.now().format(STAMP)
                + ThreadLocalRandom.current().nextInt(100, 1000);
        return Result.success(Map.of("sessionId", sid));
    }

    /** 消息按时间正序返回；带 beforeId 时取更早的一页 */
    @GetMapping("/{id}/messages")
    public Result<List<Map<String, String>>> messages(@PathVariable String id,
                                                      @RequestParam(defaultValue = "30") int limit,
                                                      @RequestParam(required = false) Long beforeId,
                                                      HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        String sid = chatLog.sanitize(id);
        if (sid == null || !sid.startsWith("u" + userId + "-")) {
            return Result.error(403, "无权查看该会话");
        }
        return Result.success(chatLog.historyWithTools(sid, userId, Math.max(1, Math.min(limit, 100)), beforeId));
    }

    @PatchMapping("/{id}")
    public Result<Void> rename(@PathVariable String id, @RequestBody Map<String, Object> body,
                               HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        String sid = chatLog.sanitize(id);
        String title = body.get("title") == null ? "" : String.valueOf(body.get("title")).trim();
        if (sid == null || !sid.startsWith("u" + userId + "-")) {
            return Result.error(403, "无权修改该会话");
        }
        if (title.isEmpty() || title.length() > 40) {
            return Result.error(400, "标题需在 1–40 个字符之间");
        }
        int updated = conversationService.rename(sid, userId, title);
        return updated > 0 ? Result.success("已重命名", null) : Result.error(404, "会话不存在");
    }

    @DeleteMapping("/{id}")
    public Result<Integer> delete(@PathVariable String id, HttpSession session) {
        Integer userId = userId(session);
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        String sid = chatLog.sanitize(id);
        if (sid == null || !sid.startsWith("u" + userId + "-")) {
            return Result.error(403, "无权删除该会话");
        }
        return Result.success("已删除", conversationService.delete(sid, userId));
    }

    private Integer userId(HttpSession session) {
        Object user = session == null ? null : session.getAttribute("user");
        return user instanceof User u ? u.getId() : null;
    }
}
