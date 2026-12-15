package com.movie.ai.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量购票助手：模型负责理解意图与组织语言，真实数据一律通过工具查询。
 * 本阶段只做「查」——影片、场次、余座；下单仍由用户在前端点确认。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAgentService {

    private static final int MAX_ROUNDS = 6;
    /** 历史按字符预算裁剪，避免一条长消息把上下文顶爆 */
    private static final int HISTORY_CHAR_BUDGET = 3000;
    private static final int HISTORY_MAX_ITEMS = 12;

    private final AiChatService chatService;
    private final AgentToolExecutor toolExecutor;
    private final AgentUserContext userContext;
    private final AgentSessionMemory sessionMemory;
    private final AgentFallbackService fallbackService;

    /** 流式事件回调：工具步骤、增量文本、以及"本轮其实是工具调用"的重置信号 */
    public interface Listener {
        default void onStep(Map<String, Object> step) {
        }

        default void onDelta(String text) {
        }

        default void onReset() {
        }
    }

    public Map<String, Object> chat(String message, List<Map<String, String>> history) {
        return chat(message, history, null, null);
    }

    public Map<String, Object> chat(String message, List<Map<String, String>> history, Listener listener) {
        return chat(message, history, null, listener);
    }

    public Map<String, Object> chat(String message, List<Map<String, String>> history, Integer userId) {
        return chat(message, history, userId, null);
    }

    public Map<String, Object> chat(String message, List<Map<String, String>> history,
                                    Integer userId, Listener listener) {
        return chat(message, history, userId, null, listener);
    }

    /**
     * @param sessionKey 会话标识，用于读写实体记忆（最近影片/场次/草稿）；
     *                   为空时退化为无记忆的单轮问答
     */
    public Map<String, Object> chat(String message, List<Map<String, String>> history,
                                    Integer userId, String sessionKey, Listener listener) {
        List<Map<String, Object>> steps = new ArrayList<>();
        try {
            return doChat(message, history, userId, sessionKey, listener, steps);
        } catch (Exception e) {
            // 模型超时 / 5xx / 网络中断：不把异常抛给前端，按规则兜底回答
            log.warn("[AI助手] 模型调用失败，走规则兜底：{}", e.getMessage());
            if (listener != null) {
                listener.onReset();
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("answer", fallbackService.answer(message, steps));
            result.put("steps", steps);
            result.put("rounds", 0);
            result.put("tokens", 0);
            result.put("degraded", true);
            putOptions(result, steps);
            result.put("followUps", followUps(steps, message));
            return result;
        }
    }

    private Map<String, Object> doChat(String message, List<Map<String, String>> history,
                                       Integer userId, String sessionKey, Listener listener,
                                       List<Map<String, Object>> steps) {
        List<Map<String, Object>> messages = buildMessages(message, history, userId, sessionKey);
        Map<String, String> turnCache = new HashMap<>();
        int tokens = 0;
        // 首轮模型可能先说“我帮你查”，随后转入工具调用，这类铺垫不该流给用户；
        // 先攒着，确认本轮没有工具调用（即直接回答）时再补发，避免面板空白到结束。
        boolean[] toolsSeen = {false};

        for (int round = 0; round < MAX_ROUNDS; round++) {
            StringBuilder pending = new StringBuilder();
            boolean[] streamed = {false};
            AiChatService.StreamResult stream = chatService.chatStream("agent", messages, AgentPrompts.TOOLS, text -> {
                streamed[0] = true;
                if (listener == null) {
                    return;
                }
                if (toolsSeen[0]) {
                    listener.onDelta(text);
                } else {
                    pending.append(text);
                }
            });

            tokens += stream.getPromptTokens() + stream.getCompletionTokens();
            List<Map<String, Object>> toolCalls = stream.getToolCalls();

            if (toolCalls == null || toolCalls.isEmpty()) {
                if (listener != null && !toolsSeen[0] && pending.length() > 0) {
                    listener.onDelta(pending.toString());
                }
                String answer = stream.getContent();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("answer", answer == null || answer.isBlank()
                        ? "抱歉，这次没组织出答案，换个说法再问一次？" : answer);
                result.put("steps", steps);
                result.put("rounds", round + 1);
                result.put("tokens", tokens);
                Map<String, Object> draft = extractDraft(steps);
                if (draft != null) {
                    result.put("draft", draft);
                }
                putOptions(result, steps);
                result.put("followUps", followUps(steps, message));
                return result;
            }

            // 这一轮其实是工具调用：若已经向前端吐过文字，通知它清掉
            if (streamed[0] && listener != null) {
                listener.onReset();
            }
            toolsSeen[0] = true;

            Map<String, Object> assistantMsg = new LinkedHashMap<>();
            assistantMsg.put("role", "assistant");
            assistantMsg.put("content", stream.getContent() == null ? "" : stream.getContent());
            assistantMsg.put("tool_calls", toolCalls);
            messages.add(assistantMsg);

            for (Map<String, Object> call : toolCalls) {
                String id = String.valueOf(call.get("id"));
                @SuppressWarnings("unchecked")
                Map<String, Object> fn = (Map<String, Object>) call.get("function");
                String name = fn == null ? "" : String.valueOf(fn.get("name"));
                String args = fn == null ? "{}" : String.valueOf(fn.get("arguments"));

                // 同一轮里重复调用同一工具同一参数，直接复用结果，不重复查库
                String callKey = name + "|" + args;
                String output;
                // 同一轮重复调用同一工具同一参数直接复用，退票/下单这类写操作也不会执行两次
                if (turnCache.containsKey(callKey)) {
                    output = turnCache.get(callKey);
                } else {
                    int before = steps.size();
                    output = toolExecutor.execute(name, args, steps, userId, sessionKey);
                    if (listener != null && steps.size() > before) {
                        listener.onStep(steps.get(steps.size() - 1));
                    }
                    turnCache.put(callKey, output);
                }
                messages.add(Map.of("role", "tool", "tool_call_id", id, "content", output));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("answer", "查询步骤有点多，我先给结论：建议直接看首页的热映列表，或者把影片和日期说得更具体一点。");
        result.put("steps", steps);
        result.put("rounds", MAX_ROUNDS);
        result.put("tokens", tokens);
        Map<String, Object> draft = extractDraft(steps);
        if (draft != null) {
            result.put("draft", draft);
        }
        putOptions(result, steps);
        result.put("followUps", followUps(steps, message));
        return result;
    }

    /** 组装消息：system（含画像与实体记忆）→ 最近 6 条历史 → 本轮问题 */
    private List<Map<String, Object>> buildMessages(String message, List<Map<String, String>> history,
                                                    Integer userId, String sessionKey) {
        List<Map<String, Object>> messages = new ArrayList<>();
        String system = AgentPrompts.systemPrompt(userContext.profile(userId));
        String memory = sessionMemory.prompt(sessionKey);
        if (!memory.isBlank()) {
            system = system + "\n" + memory;
        }
        messages.add(Map.of("role", "system", "content", system));

        if (history != null && !history.isEmpty()) {
            List<Map<String, String>> kept = new ArrayList<>();
            int budget = HISTORY_CHAR_BUDGET;
            for (int i = history.size() - 1; i >= 0 && kept.size() < HISTORY_MAX_ITEMS; i--) {
                Map<String, String> item = history.get(i);
                String role = item.get("role");
                String content = item.get("content");
                if (role == null || content == null || content.isBlank()
                        || (!"user".equals(role) && !"assistant".equals(role))) {
                    continue;
                }
                if (content.length() > budget) {
                    if (!kept.isEmpty()) {
                        break;
                    }
                    content = content.substring(content.length() - budget);
                }
                kept.add(0, Map.of("role", role, "content", content));
                budget -= content.length();
                if (budget <= 0) {
                    break;
                }
            }
            for (Map<String, String> item : kept) {
                messages.add(Map.of("role", item.get("role"), "content", item.get("content")));
            }
        }
        messages.add(Map.of("role", "user", "content", message));
        return messages;
    }

    /**
     * 按最后一步的工具生成 2-3 条可点击追问，全部由规则拼装，不额外调用模型。
     * 只给「下一句说什么」的建议，不替用户做决定。
     */
    private List<String> followUps(List<Map<String, Object>> steps, String message) {
        if (steps.isEmpty()) {
            return List.of("今天有什么热门片？", "推荐一部适合我的片", "我的订单到哪了？");
        }
        Map<String, Object> last = steps.get(steps.size() - 1);
        String tool = String.valueOf(last.get("tool"));
        List<String> out = new ArrayList<>();
        switch (tool) {
            case "list_screenings" -> {
                out.add("第一场还有好座位吗？");
                out.add("第二场呢？");
                out.add("这部片口碑怎么样？");
            }
            case "draft_order" -> {
                out.add("这场还有好座位吗？");
                out.add("中间区还有位置吗？");
            }
            case "search_movies", "get_recommendations" -> {
                String title = firstMovieTitle(last);
                if (title != null) {
                    out.add("《" + title + "》今天有什么场次？");
                }
                out.add("这部片口碑怎么样？");
            }
            case "search_policy" -> {
                out.add("发票怎么开？");
                out.add("退票要手续费吗？");
                out.add("会员有什么权益？");
            }
            case "get_my_orders" -> out.add("我最近一笔订单什么时候开场？");
            case "get_movie_reviews" -> out.add("最近一场什么时候？");
            default -> {
                // 其他工具不给建议，落到下面的兜底
            }
        }
        if (out.isEmpty()) {
            out.add("今天有什么热门片？");
            out.add("推荐一部适合我的片");
        }
        return out.stream()
                .filter(q -> !similar(q, message))
                .distinct()
                .limit(3)
                .toList();
    }

    /** 追问与刚问过的问题高度重合时不再推荐，只比字符串包含关系，不做语义判断 */
    private boolean similar(String question, String asked) {
        String a = question.replaceAll("[？?。，,！!\\s]", "");
        String b = asked == null ? "" : asked.replaceAll("[？?。，,！!\\s]", "");
        return !a.isEmpty() && !b.isEmpty() && (a.contains(b) || b.contains(a));
    }

    @SuppressWarnings("unchecked")
    private String firstMovieTitle(Map<String, Object> step) {
        Object movies = step.get("movies");
        if (movies instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map) {
            Object title = ((Map<String, Object>) list.get(0)).get("title");
            return title == null ? null : String.valueOf(title);
        }
        return null;
    }

    /** 把场次选项与影片选项一起挂到返回体上，前端据此渲染可点标签 */
    private void putOptions(Map<String, Object> result, List<Map<String, Object>> steps) {
        List<Map<String, Object>> screenings = extractOptions(steps, "screenings");
        if (screenings.isEmpty()) {
            // 当天没有场次时，用最近的可看场次作为可点选项
            screenings = extractOptions(steps, "nextAvailable");
        }
        if (!screenings.isEmpty()) {
            result.put("options", screenings);
        }
        List<Map<String, Object>> movies = extractOptions(steps, "movies");
        if (!movies.isEmpty()) {
            result.put("movies", movies);
        }
    }

    /** 从执行轨迹里取出最近一次场次查询结果，供前端渲染可点选项 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractOptions(List<Map<String, Object>> steps, String key) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            Object items = steps.get(i).get(key);
            if (items instanceof List) {
                return (List<Map<String, Object>>) items;
            }
        }
        return List.of();
    }

    /** 从执行轨迹里取出最近一次生成的订单草稿 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> extractDraft(List<Map<String, Object>> steps) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            Object draft = steps.get(i).get("draft");
            if (draft instanceof Map) {
                return (Map<String, Object>) draft;
            }
        }
        return null;
    }
}
