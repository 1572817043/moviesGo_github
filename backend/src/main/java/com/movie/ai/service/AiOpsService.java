package com.movie.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 运营看板：只做聚合查询，不碰模型。
 * 数据来源：ai_chat_message（提问/token/工具轨迹）、ai_compliance_log（拦截）、ai_report（举报）。
 */
@Service
@RequiredArgsConstructor
public class AiOpsService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> overview() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("todayChats", count("SELECT COUNT(*) FROM ai_chat_message WHERE role='user' AND create_time >= CURDATE()"));
        data.put("todayTokens", count("SELECT COALESCE(SUM(tokens),0) FROM ai_chat_message WHERE role='assistant' AND create_time >= CURDATE()"));
        data.put("weekChats", count("SELECT COUNT(*) FROM ai_chat_message WHERE role='user' AND create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)"));
        data.put("weekTokens", count("SELECT COALESCE(SUM(tokens),0) FROM ai_chat_message WHERE role='assistant' AND create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)"));
        data.put("todayBlocks", count("SELECT COUNT(*) FROM ai_compliance_log WHERE create_time >= CURDATE()"));
        data.put("pendingReports", count("SELECT COUNT(*) FROM ai_report WHERE status='pending'"));
        data.put("trend", trend());
        data.put("tools", tools());
        data.put("avgSteps", avgSteps());
        return data;
    }

    private long count(String sql) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class);
            return value == null ? 0 : value;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 近 7 天：每天提问数与 token 消耗 */
    private List<Map<String, Object>> trend() {
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            list = jdbcTemplate.queryForList("""
                    SELECT DATE_FORMAT(create_time, '%m-%d') AS day,
                           SUM(role = 'user') AS chats,
                           COALESCE(SUM(CASE WHEN role = 'assistant' THEN tokens ELSE 0 END), 0) AS tokens
                    FROM ai_chat_message
                    WHERE create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)
                    GROUP BY day
                    ORDER BY day
                    """);
        } catch (Exception ignored) {
            // 表为空或格式异常时返回空趋势
        }
        return list;
    }

    /** 近 7 天工具调用分布（按 tool 名计数，跳过 __think 占位） */
    private List<Map<String, Object>> tools() {
        Map<String, Integer> counter = new LinkedHashMap<>();
        try {
            List<String> rows = jdbcTemplate.queryForList(
                    "SELECT content FROM ai_chat_message WHERE role='tool' "
                            + "AND create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)", String.class);
            for (String row : rows) {
                try {
                    Object parsed = objectMapper.readValue(row, Object.class);
                    if (parsed instanceof List<?> steps) {
                        for (Object step : steps) {
                            if (step instanceof Map<?, ?> map && map.get("tool") != null) {
                                String tool = String.valueOf(map.get("tool"));
                                if (!tool.startsWith("__")) {
                                    counter.merge(tool, 1, Integer::sum);
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // 单条轨迹损坏不影响整体统计
                }
            }
        } catch (Exception ignored) {
        }
        List<Map<String, Object>> list = new ArrayList<>();
        counter.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("tool", e.getKey());
                    item.put("count", e.getValue());
                    list.add(item);
                });
        return list;
    }

    /** 平均每次会话的工具步骤数 ≈ 7 日工具行数 / 会话数 */
    private double avgSteps() {
        long sessions = count("SELECT COUNT(DISTINCT session_id) FROM ai_chat_message "
                + "WHERE role='user' AND create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)");
        long steps = count("SELECT COUNT(*) FROM ai_chat_message WHERE role='tool' "
                + "AND create_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)");
        if (sessions == 0) {
            return 0;
        }
        return Math.round(steps * 10.0 / sessions) / 10.0;
    }
}
