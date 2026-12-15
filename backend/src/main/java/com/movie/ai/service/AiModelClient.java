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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 单个厂商的 HTTP 客户端：按 OpenAI 兼容协议请求 /chat/completions，支持普通与 SSE 流式。
 * 不做故障转移、不写用量日志，这些都由 AiChatService 负责。
 */
@Service
public class AiModelClient {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public JsonNode post(AiProviderConfig config, List<Map<String, Object>> messages,
                         List<Map<String, Object>> tools) {
        int timeout = config.getTimeoutMs() == null ? 60000 : Math.max(config.getTimeoutMs(), 30000);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(10000));
        factory.setReadTimeout(Duration.ofMillis(timeout));

        RestClient client = RestClient.builder()
                .baseUrl(baseUrl(config.getBaseUrl()))
                .requestFactory(factory)
                .build();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", config.getChatModel());
        payload.put("messages", messages);
        payload.put("max_tokens", config.getMaxTokens() == null ? 1024 : config.getMaxTokens());
        payload.put("temperature", config.getTemperature() == null
                ? 0.7 : config.getTemperature().doubleValue());
        payload.put("stream", false);
        if (tools != null && !tools.isEmpty()) {
            payload.put("tools", tools);
            payload.put("tool_choice", "auto");
        }

        try {
            String response = client.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(payload))
                    .retrieve()
                    .body(String.class);
            return objectMapper.readTree(response);
        } catch (HttpClientErrorException e) {
            throw new IllegalStateException("模型返回 " + e.getStatusCode().value()
                    + "：" + brief(e.getResponseBodyAsString()), e);
        } catch (ResourceAccessException e) {
            throw new IllegalStateException("模型服务不可达或超时：" + brief(e.getMessage()), e);
        } catch (Exception e) {
            throw new IllegalStateException("调用失败：" + brief(e.getMessage()), e);
        }
    }

    public AiChatService.StreamResult stream(AiProviderConfig config,
                                              List<Map<String, Object>> messages,
                                              List<Map<String, Object>> tools,
                                              AiChatService.DeltaHandler onDelta) {
        int timeout = config.getTimeoutMs() == null ? 60000 : Math.max(config.getTimeoutMs(), 30000);
        long begin = System.currentTimeMillis();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", config.getChatModel());
        payload.put("messages", messages);
        payload.put("max_tokens", config.getMaxTokens() == null ? 1024 : config.getMaxTokens());
        payload.put("temperature", config.getTemperature() == null
                ? 0.7 : config.getTemperature().doubleValue());
        payload.put("stream", true);
        payload.put("stream_options", Map.of("include_usage", true));
        if (tools != null && !tools.isEmpty()) {
            payload.put("tools", tools);
            payload.put("tool_choice", "auto");
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(baseUrl(config.getBaseUrl())
                    + "/chat/completions").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(timeout);
            conn.setRequestProperty("Authorization", "Bearer " + config.getApiKey());
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(objectMapper.writeValueAsBytes(payload));
            }

            int code = conn.getResponseCode();
            if (code >= 400) {
                String body = readAll(conn.getErrorStream());
                throw new IllegalStateException("模型返回 " + code + "：" + brief(body));
            }

            AiChatService.StreamResult result = new AiChatService.StreamResult();
            StringBuilder content = new StringBuilder();
            Map<Integer, Map<String, Object>> calls = new TreeMap<>();
            parseSse(new BufferedReader(new InputStreamReader(conn.getInputStream(),
                    StandardCharsets.UTF_8)), result, content, calls, onDelta);

            result.setContent(content.toString());
            result.setToolCalls(new ArrayList<>(calls.values()));
            result.setLatencyMs((int) (System.currentTimeMillis() - begin));
            if (result.getModel() == null || result.getModel().isBlank()) {
                result.setModel(config.getChatModel());
            }
            return result;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new TransportException("调用失败：" + brief(e.getMessage()));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 传输层异常：断连、超时；如果还没向前端吐字，可以安全切下一家 */
    public static class TransportException extends IllegalStateException {
        public TransportException(String message) {
            super(message);
        }
    }

    private void parseSse(BufferedReader reader, AiChatService.StreamResult result,
                          StringBuilder content, Map<Integer, Map<String, Object>> calls,
                          AiChatService.DeltaHandler onDelta) throws Exception {
        String line;
        while ((line = reader.readLine()) != null) {
            if (!line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.isEmpty()) {
                continue;
            }
            if ("[DONE]".equals(data)) {
                break;
            }
            JsonNode node = objectMapper.readTree(data);
            if (node.hasNonNull("model")) {
                result.setModel(node.get("model").asText());
            }
            JsonNode usage = node.path("usage");
            if (usage.isObject()) {
                result.setPromptTokens(usage.path("prompt_tokens").asInt(0));
                result.setCompletionTokens(usage.path("completion_tokens").asInt(0));
            }
            JsonNode choice = node.path("choices").path(0);
            JsonNode delta = choice.path("delta");
            String piece = delta.path("content").asText("");
            if (!piece.isEmpty()) {
                content.append(piece);
                if (onDelta != null) {
                    onDelta.onDelta(piece);
                }
            }
            mergeToolCall(delta.path("tool_calls"), calls);
            String finish = choice.path("finish_reason").asText("");
            if (!finish.isEmpty()) {
                result.setFinishReason(finish);
            }
        }
    }

    private void mergeToolCall(JsonNode toolCalls, Map<Integer, Map<String, Object>> calls) {
        if (!toolCalls.isArray()) {
            return;
        }
        for (JsonNode item : toolCalls) {
            int idx = item.path("index").asInt(0);
            Map<String, Object> acc = calls.computeIfAbsent(idx, key -> {
                Map<String, Object> holder = new LinkedHashMap<>();
                holder.put("id", "");
                holder.put("type", "function");
                Map<String, Object> fn = new LinkedHashMap<>();
                fn.put("name", "");
                fn.put("arguments", "");
                holder.put("function", fn);
                return holder;
            });
            if (item.hasNonNull("id") && String.valueOf(acc.get("id")).isEmpty()) {
                acc.put("id", item.get("id").asText());
            }
            JsonNode fnNode = item.path("function");
            @SuppressWarnings("unchecked")
            Map<String, Object> fn = (Map<String, Object>) acc.get("function");
            if (fnNode.hasNonNull("name")) {
                fn.put("name", String.valueOf(fn.get("name")) + fnNode.get("name").asText());
            }
            if (fnNode.hasNonNull("arguments")) {
                fn.put("arguments", String.valueOf(fn.get("arguments")) + fnNode.get("arguments").asText());
            }
        }
    }

    private String readAll(InputStream in) {
        if (in == null) {
            return "";
        }
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[1024];
            int len;
            while ((len = reader.read(buf)) != -1) {
                sb.append(buf, 0, len);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String baseUrl(String url) {
        String base = url == null ? "" : url.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/anthropic")) {
            base = base.substring(0, base.length() - "/anthropic".length());
        }
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0, base.length() - "/chat/completions".length());
        }
        if (base.endsWith("/v1")) {
            base = base.substring(0, base.length() - "/v1".length());
        }
        return base;
    }

    private String brief(String msg) {
        if (msg == null) {
            return "未知错误";
        }
        String cleaned = msg.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 180 ? cleaned.substring(0, 180) + "..." : cleaned;
    }
}
