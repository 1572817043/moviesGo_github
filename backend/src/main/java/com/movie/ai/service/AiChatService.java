package com.movie.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.movie.ai.entity.AiProviderConfig;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 统一的大模型调用入口：按优先级尝试多个厂商，失败自动切下一家，并记录用量。
 * HTTP 细节在 AiModelClient，熔断状态在 AiProviderPool，本类只负责编排。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiChatService {

    private final AiProviderPool providerPool;
    private final AiModelClient modelClient;
    private final AiUsageLogger usageLogger;

    @Data
    public static class ChatResult {
        private String content;
        private String model;
        private String provider;
        private boolean fallback;
        private int promptTokens;
        private int completionTokens;
        private int latencyMs;
    }

    @Data
    public static class StreamResult {
        private String model;
        private String content = "";
        private String finishReason = "";
        private String provider;
        private boolean fallback;
        private int promptTokens;
        private int completionTokens;
        private int latencyMs;
        private List<Map<String, Object>> toolCalls = new ArrayList<>();

        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }

    @FunctionalInterface
    public interface DeltaHandler {
        void onDelta(String text);
    }

    /** 所有厂商都不可用：上层据此走规则兜底或提示手动操作 */
    public static class UnavailableException extends IllegalStateException {
        public UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public AiProviderConfig defaultConfig() {
        return providerPool.primary();
    }

    public ChatResult chat(String scene, String systemPrompt, String userPrompt) {
        List<Map<String, Object>> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(Map.of("role", "system", "content", systemPrompt));
        }
        messages.add(Map.of("role", "user", "content", userPrompt));
        return chat(scene, messages);
    }

    public ChatResult chat(String scene, List<Map<String, Object>> messages) {
        long begin = System.currentTimeMillis();
        CallResult call = callWithFailover(scene, messages, null);
        JsonNode root = call.root();
        ChatResult result = new ChatResult();
        result.setContent(root.path("choices").path(0).path("message").path("content").asText(""));
        result.setModel(root.path("model").asText(call.config().getChatModel()));
        result.setProvider(call.config().getName());
        result.setFallback(call.fallback());
        result.setPromptTokens(root.path("usage").path("prompt_tokens").asInt(0));
        result.setCompletionTokens(root.path("usage").path("completion_tokens").asInt(0));
        result.setLatencyMs((int) (System.currentTimeMillis() - begin));
        return result;
    }

    public JsonNode chatRaw(String scene, List<Map<String, Object>> messages,
                            List<Map<String, Object>> tools) {
        return callWithFailover(scene, messages, tools).root();
    }

    /**
     * 流式对话：按优先级逐家尝试。只有在这一家还没向前端吐字时，
     * 才允许切下一家；已经输出一半再切会产生重复文本。
     */
    public StreamResult chatStream(String scene, List<Map<String, Object>> messages,
                                   List<Map<String, Object>> tools, DeltaHandler onDelta) {
        boolean needTools = tools != null && !tools.isEmpty();
        List<AiProviderConfig> configs = providerPool.candidates(needTools);
        if (configs.isEmpty()) {
            throw new UnavailableException(noProviderMessage(needTools), null);
        }

        Exception last = null;
        for (int i = 0; i < configs.size(); i++) {
            AiProviderConfig config = configs.get(i);
            boolean fallback = i > 0;
            AtomicBoolean emitted = new AtomicBoolean(false);
            DeltaHandler guarded = text -> {
                emitted.set(true);
                if (onDelta != null) {
                    onDelta.onDelta(text);
                }
            };
            long begin = System.currentTimeMillis();
            try {
                StreamResult result = modelClient.stream(config, messages, tools, guarded);
                result.setProvider(config.getName());
                result.setFallback(fallback);
                providerPool.success(config);
                usageLogger.successStream(scene, config, result, fallback);
                if (fallback) {
                    log.info("[模型池] 流式请求已切换到备用厂商：{}", config.getName());
                }
                return result;
            } catch (Exception e) {
                providerPool.failure(config, e);
                usageLogger.failure(scene, config, begin, e.getMessage());
                last = e;
                if (emitted.get()) {
                    // 已经吐过字，不能换厂商重放，否则用户会看到两段开头
                    throw e;
                }
                log.warn("[模型池] 流式请求失败，尝试下一家：{} {}", config.getName(), e.getMessage());
            }
        }
        throw new UnavailableException("所有 AI 服务暂时不可用，请稍后再试", last);
    }

    private CallResult callWithFailover(String scene, List<Map<String, Object>> messages,
                                        List<Map<String, Object>> tools) {
        boolean needTools = tools != null && !tools.isEmpty();
        List<AiProviderConfig> configs = providerPool.candidates(needTools);
        if (configs.isEmpty()) {
            throw new UnavailableException(noProviderMessage(needTools), null);
        }

        Exception last = null;
        for (int i = 0; i < configs.size(); i++) {
            AiProviderConfig config = configs.get(i);
            boolean fallback = i > 0;
            long begin = System.currentTimeMillis();
            try {
                JsonNode root = modelClient.post(config, messages, tools);
                providerPool.success(config);
                usageLogger.success(scene, config, root, begin, fallback);
                if (fallback) {
                    log.info("[模型池] 请求已切换到备用厂商：{}", config.getName());
                }
                return new CallResult(root, config, fallback);
            } catch (Exception e) {
                providerPool.failure(config, e);
                usageLogger.failure(scene, config, begin, e.getMessage());
                last = e;
                log.warn("[模型池] 厂商 {} 失败，尝试下一家：{}", config.getName(), e.getMessage());
            }
        }
        throw new UnavailableException("所有 AI 服务暂时不可用，请稍后再试", last);
    }

    private String noProviderMessage(boolean needTools) {
        if (providerPool.primary() == null) {
            return "尚未配置可用的模型，请先到「AI 配置」里添加一条";
        }
        if (needTools) {
            return "当前没有可用且支持工具调用的模型，请检查「AI 配置」";
        }
        return "所有 AI 服务正在冷却或已停用，请稍后再试";
    }

    private record CallResult(JsonNode root, AiProviderConfig config, boolean fallback) {
    }
}
