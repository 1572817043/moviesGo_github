package com.movie.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.movie.ai.entity.AiProviderConfig;
import com.movie.ai.entity.AiUsageLog;
import com.movie.ai.mapper.AiUsageLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * AI 用量审计：记录每次调用实际用的厂商、是否兜底、耗时与错误。
 * 写日志失败不影响主流程。
 */
@Service
@RequiredArgsConstructor
public class AiUsageLogger {

    private final AiUsageLogMapper usageLogMapper;

    public void success(String scene, AiProviderConfig config, JsonNode root,
                        long begin, boolean fallback) {
        AiUsageLog log = base(scene, config, fallback);
        log.setModel(root.path("model").asText(config.getChatModel()));
        log.setPromptTokens(root.path("usage").path("prompt_tokens").asInt(0));
        log.setCompletionTokens(root.path("usage").path("completion_tokens").asInt(0));
        log.setLatencyMs((int) (System.currentTimeMillis() - begin));
        log.setSuccess(1);
        insert(log);
    }

    public void successStream(String scene, AiProviderConfig config,
                              AiChatService.StreamResult result, boolean fallback) {
        AiUsageLog log = base(scene, config, fallback);
        log.setModel(result.getModel() == null ? config.getChatModel() : result.getModel());
        log.setPromptTokens(result.getPromptTokens());
        log.setCompletionTokens(result.getCompletionTokens());
        log.setLatencyMs(result.getLatencyMs());
        log.setSuccess(1);
        insert(log);
    }

    public void failure(String scene, AiProviderConfig config, long begin, String error) {
        AiUsageLog log = base(scene, config, false);
        log.setModel(config.getChatModel());
        log.setLatencyMs((int) (System.currentTimeMillis() - begin));
        log.setSuccess(0);
        log.setErrorMsg(error != null && error.length() > 240 ? error.substring(0, 240) : error);
        insert(log);
    }

    private AiUsageLog base(String scene, AiProviderConfig config, boolean fallback) {
        AiUsageLog log = new AiUsageLog();
        log.setScene(scene);
        log.setProviderId(config.getId());
        log.setProviderName(config.getName());
        log.setFallback(fallback ? 1 : 0);
        log.setCreateTime(LocalDateTime.now());
        return log;
    }

    private void insert(AiUsageLog log) {
        try {
            usageLogMapper.insert(log);
        } catch (Exception ignored) {
            // 审计写入失败不影响主流程
        }
    }
}
