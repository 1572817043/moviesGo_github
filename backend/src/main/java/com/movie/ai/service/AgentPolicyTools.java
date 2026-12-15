package com.movie.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 助手里的规则查询工具：退改签、儿童票、发票、会员等条款。
 *
 * <p>与 {@link AgentUserTools} 同属「可插拔工具」，从 AgentToolExecutor 拆出，
 * 保证执行器只做分发、单文件不超限。这里不调用大模型，只把条款原文交给主模型组织语言。</p>
 */
@Service
@RequiredArgsConstructor
public class AgentPolicyTools {

    private final KbSearchService kbSearchService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 检索知识库并返回条款原文与出处；命中不足时明确告诉模型「没查到，别猜」 */
    public String searchPolicy(Map<String, Object> args, List<Map<String, Object>> steps) throws Exception {
        String question = str(args.get("question"));
        if (question.isBlank()) {
            return errorStep(steps, args, "请告诉我要查询的规则问题");
        }

        List<KbSearchService.Hit> hits = kbSearchService.search(question, 3);
        List<Map<String, Object>> refs = new ArrayList<>();
        double top = hits.isEmpty() ? 0 : hits.get(0).getRaw();
        for (KbSearchService.Hit hit : hits) {
            // 与首位差距过大的片段只是沾边，给模型反而容易误导
            if (hit.getRaw() < Math.max(1, top * 0.4)) {
                continue;
            }
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("doc", hit.getChunk().getDocName());
            ref.put("heading", hit.getChunk().getHeading());
            ref.put("content", clip(hit.getChunk().getContent(), 240));
            refs.add(ref);
            if (refs.size() >= 3) {
                break;
            }
        }

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "search_policy");
        step.put("label", "查规则库");
        step.put("args", args);
        step.put("count", refs.size());
        step.put("summary", refs.isEmpty() ? "没有匹配条款" : "命中 " + refs.size() + " 条条款");
        if (!refs.isEmpty()) {
            step.put("refs", refs);
        }
        steps.add(step);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("refs", refs);
        payload.put("note", refs.isEmpty()
                ? "知识库没有相关条款，如实说明没查到并建议联系人工客服，不要凭印象作答"
                : "只能依据 refs 回答，句末用《文档·条款》标注出处，不要补充条款以外的政策");
        return objectMapper.writeValueAsString(payload);
    }

    private String errorStep(List<Map<String, Object>> steps, Map<String, Object> args, String message) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "search_policy");
        step.put("label", "查规则库");
        step.put("args", args);
        step.put("count", 0);
        step.put("summary", message);
        steps.add(step);
        return "{\"error\":\"" + message + "\"}";
    }

    private String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replaceAll("\\s+", " ").trim();
        return cleaned.length() > max ? cleaned.substring(0, max) + "…" : cleaned;
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
