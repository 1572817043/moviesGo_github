package com.movie.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.compliance.PiiMasker;
import com.movie.ai.entity.AiChatMessage;
import com.movie.ai.mapper.AiChatMessageMapper;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话记录：把每轮问答落进 ai_chat_message，供后台追踪与上下文回放。
 *
 * <p>两个原则：写库失败绝不影响回答（全部 try/catch 吞掉并打日志）；
 * 内容超长截断，避免一条记录把 text 字段撑爆。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiChatLogService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int MAX_CONTENT = 4000;
    private static final int DEFAULT_HISTORY = 10;

    private final AiChatMessageMapper mapper;
    private final PiiMasker piiMasker;
    private final AiConversationService conversationService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 登录用户按「用户 + 日期」归档，一天内的问答归到一条会话 */
    public String sessionOf(Integer userId, HttpSession session) {
        if (userId != null) {
            return "u" + userId + "-" + LocalDate.now().format(DAY);
        }
        String sid = session == null ? null : session.getId();
        return sid == null ? "guest-" + LocalDate.now().format(DAY) : "s" + sid;
    }

    /** 规范化外部传进来的会话号，只保留字母数字和 - _ ，长度不超过 64 */
    public String sanitize(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        String cleaned = sessionId.trim().replaceAll("[^A-Za-z0-9_-]", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    public void recordUser(String sessionId, Integer userId, String content) {
        record(sessionId, userId, "user", content, 0);
    }

    public void recordAssistant(String sessionId, Integer userId, String content, Integer tokens) {
        record(sessionId, userId, "assistant", content, tokens == null ? 0 : tokens);
    }

    /** 工具调用轨迹，一次问答一行，内容为步骤数组的 JSON */
    public void recordSteps(String sessionId, Integer userId, Object steps) {
        if (steps == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(steps);
            if (json.length() > 8) {
                record(sessionId, userId, "tool", json, 0);
            }
        } catch (Exception e) {
            log.warn("记录工具轨迹失败：{}", e.getMessage());
        }
    }

    public void record(String sessionId, Integer userId, String role, String content, Integer tokens) {
        if (sessionId == null || content == null || content.isBlank()) {
            return;
        }
        try {
            AiChatMessage msg = new AiChatMessage();
            msg.setSessionId(sessionId);
            msg.setUserId(userId);
            msg.setRole(role);
            // 落库前脱敏：手机号/身份证/邮箱/银行卡
            String masked = piiMasker.mask(content);
            msg.setContent(masked.length() > MAX_CONTENT ? masked.substring(0, MAX_CONTENT) : masked);
            msg.setTokens(tokens == null ? 0 : tokens);
            msg.setCreateTime(LocalDateTime.now());
            mapper.insert(msg);
            if ("user".equals(role)) {
                conversationService.touch(sessionId, userId, content);
            }
        } catch (Exception e) {
            log.warn("写入对话记录失败（不影响回答）：{}", e.getMessage());
        }
    }

    public List<Map<String, String>> history(String sessionId, Integer userId, int limit) {
        return history(sessionId, userId, limit, null);
    }

    public List<Map<String, String>> history(String sessionId, Integer userId, int limit, Long beforeId) {
        return query(sessionId, limit, beforeId, List.of("user", "assistant"));
    }

    /** 会话回放用：连工具轨迹一起取，前端可据此还原步骤、场次与订单草稿 */
    public List<Map<String, String>> historyWithTools(String sessionId, Integer userId, int limit, Long beforeId) {
        return query(sessionId, limit, beforeId, List.of("user", "assistant", "tool"));
    }

    /** 取某会话最近若干条问答，按时间正序；beforeId 用于向前翻页 */
    private List<Map<String, String>> query(String sessionId, int limit, Long beforeId, List<String> roles) {
        if (sessionId == null) {
            return List.of();
        }
        try {
            LambdaQueryWrapper<AiChatMessage> q = new LambdaQueryWrapper<AiChatMessage>()
                    .eq(AiChatMessage::getSessionId, sessionId)
                    .in(AiChatMessage::getRole, roles)
                    .lt(beforeId != null, AiChatMessage::getId, beforeId)
                    .orderByDesc(AiChatMessage::getId)
                    .last("LIMIT " + Math.max(1, Math.min(limit, 200)));
            List<AiChatMessage> rows = mapper.selectList(q);
            List<Map<String, String>> out = new ArrayList<>();
            for (int i = rows.size() - 1; i >= 0; i--) {
                AiChatMessage m = rows.get(i);
                Map<String, String> item = new LinkedHashMap<>();
                item.put("id", String.valueOf(m.getId()));
                item.put("role", m.getRole());
                item.put("content", m.getContent());
                out.add(item);
            }
            return out;
        } catch (Exception e) {
            log.warn("读取对话记录失败：{}", e.getMessage());
            return List.of();
        }
    }

    public List<Map<String, String>> history(String sessionId, Integer userId) {
        return history(sessionId, userId, DEFAULT_HISTORY);
    }

    /** 依法留存不少于 6 个月：每天凌晨清理 180 天前的记录 */
    @Scheduled(cron = "0 20 3 * * ?")
    public void purgeOld() {
        try {
            int n = mapper.delete(new LambdaQueryWrapper<AiChatMessage>()
                    .lt(AiChatMessage::getCreateTime, LocalDateTime.now().minusDays(AiCompliance.RETENTION_DAYS)));
            if (n > 0) {
                log.info("清理 {} 天前的对话记录 {} 条（法定留存期满）", AiCompliance.RETENTION_DAYS, n);
            }
        } catch (Exception e) {
            log.warn("清理对话记录失败：{}", e.getMessage());
        }
    }

    /** 用户删除自己的某个会话记录（个人信息删除权） */
    public int deleteSession(String sessionId, Integer userId) {
        String sid = sanitize(sessionId);
        if (sid == null) {
            return 0;
        }
        if (userId != null && !sid.startsWith("u" + userId + "-")) {
            return 0;
        }
        if (userId == null && !sid.startsWith("s")) {
            return 0;
        }
        return mapper.delete(new LambdaQueryWrapper<AiChatMessage>().eq(AiChatMessage::getSessionId, sid));
    }
}
