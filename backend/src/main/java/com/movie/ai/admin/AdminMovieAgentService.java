package com.movie.ai.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.ai.service.AiChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端「AI 上片」的编排：模型负责理解与组织语言，资料与排片全部走工具。
 * 与用户端购票助手分开，避免管理员工具被普通会话调用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMovieAgentService {

    private static final int MAX_ROUNDS = 5;

    private final AiChatService chatService;
    private final AdminMovieTools tools;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> chat(String message, List<Map<String, String>> history, Integer adminId) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", AdminMoviePrompts.systemPrompt()));
        if (history != null) {
            int start = Math.max(0, history.size() - 8);
            for (int i = start; i < history.size(); i++) {
                Map<String, String> item = history.get(i);
                String role = item.get("role");
                String content = item.get("content");
                if (content == null || content.isBlank()) {
                    continue;
                }
                if (!"user".equals(role) && !"assistant".equals(role)) {
                    continue;
                }
                messages.add(Map.of("role", role,
                        "content", content.length() > 800 ? content.substring(0, 800) : content));
            }
        }
        messages.add(Map.of("role", "user", "content", message));

        AdminMovieTools.Context ctx = new AdminMovieTools.Context(adminId);
        List<Map<String, Object>> steps = new ArrayList<>();
        int tokens = 0;
        String answer = "";
        int rounds = 0;
        boolean modelFailed = false;

        try {
            for (int round = 0; round < MAX_ROUNDS; round++) {
                rounds = round + 1;
                JsonNode root = chatService.chatRaw("admin_movie", messages, AdminMoviePrompts.TOOLS);
                tokens += root.path("usage").path("prompt_tokens").asInt(0)
                        + root.path("usage").path("completion_tokens").asInt(0);
                JsonNode msg = root.path("choices").path(0).path("message");
                JsonNode calls = msg.path("tool_calls");

                if (!calls.isArray() || calls.isEmpty()) {
                    answer = msg.path("content").asText("");
                    break;
                }

                List<Map<String, Object>> toolCalls = objectMapper.convertValue(calls,
                        new TypeReference<List<Map<String, Object>>>() {
                        });
                Map<String, Object> assistant = new LinkedHashMap<>();
                assistant.put("role", "assistant");
                assistant.put("content", msg.path("content").asText(""));
                assistant.put("tool_calls", toolCalls);
                messages.add(assistant);

                for (Map<String, Object> call : toolCalls) {
                    String id = String.valueOf(call.getOrDefault("id", ""));
                    @SuppressWarnings("unchecked")
                    Map<String, Object> fn = (Map<String, Object>) call.get("function");
                    String name = fn == null ? "" : String.valueOf(fn.get("name"));
                    String args = fn == null ? "{}" : String.valueOf(fn.get("arguments"));
                    String output = tools.execute(name, args, steps, ctx);
                    messages.add(Map.of("role", "tool", "tool_call_id", id, "content", output));
                }
            }
        } catch (Exception e) {
            modelFailed = true;
            log.warn("[AI上片] 编排失败：{}", e.getMessage());
            answer = ctx.lastDraftView != null
                    ? "草案已经生成，请核对下方信息后确认上架。"
                    : "AI 服务暂时不可用，已切换手动上片：请点下方「去手动上片」填写影片，排片可在「场次管理」里补。";
        }

        if (answer == null || answer.isBlank()) {
            answer = ctx.lastDraftView != null
                    ? "草案已生成，请核对下方信息后确认上架。"
                    : "我没能理解这次需求，请把片名、上映日期、影厅和场次说得更具体一点。";
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("answer", answer);
        result.put("steps", steps);
        result.put("rounds", rounds);
        result.put("tokens", tokens);
        result.put("fallback", modelFailed && ctx.lastDraftView == null);
        if (ctx.lastDraftView != null) {
            result.put("draft", ctx.lastDraftView);
        }
        return result;
    }
}
