package com.movie.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.ai.entity.AiProviderConfig;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型连通性探测：按 OpenAI 兼容协议请求 /chat/completions。
 * 不依赖 Spring AI 的客户端构造，换成任何兼容服务都能测。
 */
@Service
public class AiConnectivityService {

    /** Spring Boot 4 默认使用 Jackson 3，此处按需构造 Jackson 2 实例，避免与全局配置冲突 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> test(AiProviderConfig config) {
        Map<String, Object> result = new LinkedHashMap<>();
        long begin = System.currentTimeMillis();
        int timeout = config.getTimeoutMs() == null ? 20000 : config.getTimeoutMs();

        String base;
        try {
            base = normalizeBaseUrl(config.getBaseUrl());
        } catch (Exception e) {
            return fail(result, begin, "接口地址无效：" + e.getMessage());
        }

        // 有人会从 Claude Code 的配置里直接复制 /anthropic 入口，这里自动纠正
        String hint = null;
        if (base.endsWith("/anthropic")) {
            base = base.substring(0, base.length() - "/anthropic".length());
            hint = "已自动去掉 /anthropic 后缀：该入口使用 Anthropic 协议，本项目使用 OpenAI 协议";
        }
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0, base.length() - "/chat/completions".length());
        }
        if (base.endsWith("/v1")) {
            base = base.substring(0, base.length() - "/v1".length());
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.min(timeout, 10000)));
        factory.setReadTimeout(Duration.ofMillis(timeout));

        RestClient client = RestClient.builder()
                .baseUrl(base)
                .requestFactory(factory)
                .build();

        try {
            Map<String, Object> payload = Map.of(
                    "model", config.getChatModel(),
                    "messages", List.of(Map.of("role", "user", "content", "只回复 ok 两个字符")),
                    "max_tokens", 16,
                    "stream", false
            );

            String response = client.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(payload))
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(response);
            String reply = root.path("choices").path(0).path("message").path("content").asText("");

            result.put("ok", true);
            result.put("latencyMs", System.currentTimeMillis() - begin);
            result.put("model", root.path("model").asText(config.getChatModel()));
            result.put("reply", reply);
            result.put("promptTokens", root.path("usage").path("prompt_tokens").asInt(0));
            result.put("completionTokens", root.path("usage").path("completion_tokens").asInt(0));
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            String msg = switch (status) {
                case 401, 403 -> "密钥无效或没有该模型的访问权限";
                case 404 -> "接口地址不正确，应填根地址，如 https://api.deepseek.com";
                case 429 -> "请求频率或额度已超限，请稍后再试";
                default -> "服务返回 " + status + "：" + brief(e.getMessage());
            };
            fail(result, begin, msg);
            result.put("status", status);
        } catch (ResourceAccessException e) {
            fail(result, begin, "网络不可达或超时（" + brief(e.getMessage()) + "）");
        } catch (Exception e) {
            fail(result, begin, brief(e.getMessage()));
        }

        if (hint != null) {
            result.put("hint", hint);
        }
        return result;
    }

    private Map<String, Object> fail(Map<String, Object> result, long begin, String message) {
        result.put("ok", false);
        result.put("latencyMs", System.currentTimeMillis() - begin);
        result.put("message", message);
        return result;
    }

    private String brief(String msg) {
        if (msg == null) {
            return "未知错误";
        }
        String cleaned = msg.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 160 ? cleaned.substring(0, 160) + "..." : cleaned;
    }

    private String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("未填写");
        }
        String url = baseUrl.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (!url.startsWith("http")) {
            throw new IllegalArgumentException("需以 http:// 或 https:// 开头");
        }
        return url;
    }
}
