package com.movie.ai.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规则问答：检索知识库片段 → 交给模型组织回答 → 返回答案与出处。
 * 模型只被允许依据检索到的片段作答，检索不到时不调用模型，直接回退。
 */
@Service
@RequiredArgsConstructor
public class AiQaService {

    private static final int TOP_K = 4;
    private static final int SNIPPET_LEN = 160;

    private final KbSearchService searchService;
    private final AiChatService chatService;

    private static final String SYSTEM_PROMPT = """
            你是影城的在线客服。规则如下：
            1. 只能依据【资料】中的内容回答，不得使用资料以外的知识，也不得推测。
            2. 如果【资料】里找不到答案，直接回答：这个问题我这边没有查到相关规定，建议联系人工客服。
            3. 回答控制在 120 字以内，口语化、直接给结论，不要分点罗列，不要重复问题。
            4. 回答的最后另起一行，用《文档名·条款标题》标注依据。
            """;

    public Map<String, Object> ask(String question) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("question", question);

        List<KbSearchService.Hit> hits = searchService.search(question, TOP_K);
        if (hits.isEmpty()) {
            result.put("answer", "这个问题我这边没有查到相关规定，建议联系人工客服。");
            result.put("refs", List.of());
            result.put("fallback", true);
            return result;
        }

        StringBuilder context = new StringBuilder();
        List<Map<String, Object>> refs = new ArrayList<>();
        double topRaw = hits.get(0).getRaw();
        int no = 1;
        for (KbSearchService.Hit hit : hits) {
            // 只保留与首位得分接近的片段，避免把仅仅沾边的条款也算作出处
            if (hit.getRaw() < Math.max(1, topRaw * 0.4)) {
                continue;
            }
            String doc = hit.getChunk().getDocName();
            String heading = hit.getChunk().getHeading();
            String content = hit.getChunk().getContent();

            context.append("【资料").append(no).append("】《").append(doc).append("·").append(heading).append("》\n");
            context.append(content).append("\n\n");

            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("doc", doc);
            ref.put("heading", heading);
            ref.put("snippet", content.length() > SNIPPET_LEN ? content.substring(0, SNIPPET_LEN) + "…" : content);
            refs.add(ref);
            no++;
        }

        if (refs.isEmpty()) {
            result.put("answer", "这个问题我这边没有查到相关规定，建议联系人工客服。");
            result.put("refs", List.of());
            result.put("fallback", true);
            return result;
        }

        String userPrompt = context + "\n【问题】" + question + "\n\n请按规则作答。";
        try {
            AiChatService.ChatResult chat = chatService.chat("qa", SYSTEM_PROMPT, userPrompt);
            result.put("answer", chat.getContent());
            result.put("refs", refs);
            result.put("fallback", false);
            result.put("model", chat.getModel());
            result.put("latencyMs", chat.getLatencyMs());
            result.put("tokens", chat.getPromptTokens() + chat.getCompletionTokens());
            return result;
        } catch (RuntimeException e) {
            // 模型不可用时退化为「只给规则原文」，保证功能不中断
            result.put("answer", ruleOnlyAnswer(refs));
            result.put("refs", refs);
            result.put("fallback", true);
            result.put("degraded", true);
            result.put("degradedReason", e.getMessage());
            return result;
        }
    }

    /** 降级文案：直接把命中的条款原文摘给用户 */
    private String ruleOnlyAnswer(List<Map<String, Object>> refs) {
        Map<String, Object> top = refs.get(0);
        String heading = String.valueOf(top.get("heading"));
        String snippet = String.valueOf(top.get("snippet"));
        if (snippet.startsWith(heading)) {
            snippet = snippet.substring(heading.length()).trim();
        }
        return "AI 客服暂时不可用，先为你摘录规则原文：《"
                + top.get("doc") + "·" + heading + "》" + snippet;
    }
}
