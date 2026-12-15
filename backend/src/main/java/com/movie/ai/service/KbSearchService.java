package com.movie.ai.service;

import com.movie.ai.entity.KbChunk;
import com.movie.ai.mapper.KbChunkMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量检索：词法打分，不依赖 embedding 服务。
 * 在文档规模有限（数十段）且无向量化接口的条件下，词法召回足以支撑规则问答。
 */
@Service
@RequiredArgsConstructor
public class KbSearchService {

    private static final Pattern ASCII_WORD = Pattern.compile("[a-zA-Z0-9]{2,}");
    private static final Pattern NON_CHINESE = Pattern.compile("[^\\u4e00-\\u9fa5]+");

    /** 疑问词与高频虚词，参与打分只会引入噪声 */
    private static final Set<String> STOP = Set.of(
            "怎么", "什么", "可以", "能否", "是否", "多少", "请问", "我要", "我的",
            "能不", "不能", "如何", "哪些", "这个", "那个", "多久", "一下", "谢谢",
            "现在", "已经", "还是", "就是", "如果", "因为", "所以", "但是", "然后",
            "的话", "么办", "怎么办", "怎样"
    );

    private final KbChunkMapper chunkMapper;

    @Data
    public static class Hit {
        private final KbChunk chunk;
        private final double score;
        /** 归一化前的原始命中次数，用于判断是否属于"确实提到过" */
        private final double raw;
    }

    public List<Hit> search(String question, int topK) {
        List<String> tokens = tokenize(question);
        if (tokens.isEmpty()) {
            return List.of();
        }

        List<KbChunk> all = chunkMapper.selectList(null);
        List<Hit> hits = new ArrayList<>();
        for (KbChunk chunk : all) {
            String content = chunk.getContent() == null ? "" : chunk.getContent();
            String heading = chunk.getHeading() == null ? "" : chunk.getHeading();

            double score = 0;
            for (String token : tokens) {
                int inBody = count(content, token);
                int inHeading = count(heading, token);
                if (inBody > 0 || inHeading > 0) {
                    score += inBody + inHeading * 2.0;
                }
            }
            if (score <= 0) {
                continue;
            }
            double raw = score;
            // 长度惩罚：同等命中下优先较短的条款，避免长文段霸榜
            score = score / (1 + Math.log10(1 + content.length() / 100.0));
            hits.add(new Hit(chunk, score, raw));
        }

        hits.sort(Comparator.comparingDouble(Hit::getScore).reversed());
        return hits.size() > topK ? hits.subList(0, topK) : hits;
    }

    /** 中文按二元切分，英文数字按整词；去停用词后去重 */
    List<String> tokenize(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return List.of();
        }

        Matcher ascii = ASCII_WORD.matcher(text);
        while (ascii.find()) {
            tokens.add(ascii.group().toLowerCase());
        }

        String chineseOnly = NON_CHINESE.matcher(text).replaceAll(" ");
        for (String segment : chineseOnly.split("\\s+")) {
            if (segment.isBlank()) {
                continue;
            }
            if (segment.length() == 1) {
                tokens.add(segment);
                continue;
            }
            for (int i = 0; i + 2 <= segment.length(); i++) {
                String bigram = segment.substring(i, i + 2);
                if (!STOP.contains(bigram)) {
                    tokens.add(bigram);
                }
            }
        }
        return new ArrayList<>(tokens);
    }

    private int count(String text, String token) {
        if (text.isEmpty() || token.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(token, from);
            if (idx < 0) {
                break;
            }
            count++;
            from = idx + token.length();
        }
        return count;
    }

    /** 知识库概况：总切片数与按文档分组数量 */
    public java.util.Map<String, Object> stats() {
        java.util.List<com.movie.ai.entity.KbChunk> chunks = chunkMapper.selectList(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<com.movie.ai.entity.KbChunk>lambdaQuery()
                        .orderByAsc(com.movie.ai.entity.KbChunk::getDocName)
                        .orderByAsc(com.movie.ai.entity.KbChunk::getChunkIndex));
        java.util.Map<String, Long> byDoc = new java.util.LinkedHashMap<>();
        for (com.movie.ai.entity.KbChunk chunk : chunks) {
            byDoc.merge(chunk.getDocName(), 1L, Long::sum);
        }
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("total", chunks.size());
        result.put("docs", byDoc);
        return result;
    }
}
