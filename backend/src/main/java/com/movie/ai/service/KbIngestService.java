package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.ai.entity.KbChunk;
import com.movie.ai.mapper.KbChunkMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库入库：把 resources/ai/kb 下的 Markdown 规则文档按「## 条款」切段写入 kb_chunk。
 * 文档规模很小（数十段），启动时全量重建即可，无需增量同步。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbIngestService {

    private final KbChunkMapper chunkMapper;

    /** 启动后若知识库为空则自动导入一次 */
    @EventListener(ApplicationReadyEvent.class)
    public void initOnStartup() {
        try {
            Long count = chunkMapper.selectCount(Wrappers.<KbChunk>lambdaQuery());
            if (count == null || count == 0) {
                Map<String, Object> result = ingest();
                log.info("[AI-KB] 知识库初始化完成：{} 段", result.get("chunks"));
            }
        } catch (Exception e) {
            log.warn("[AI-KB] 知识库初始化失败：{}", e.getMessage());
        }
    }

    public Map<String, Object> ingest() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath*:ai/kb/*.md");

        // 全量重建：先清空，避免条款调整后残留旧片段
        chunkMapper.delete(Wrappers.<KbChunk>lambdaQuery().isNotNull(KbChunk::getId));

        int total = 0;
        List<String> docs = new ArrayList<>();
        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null) {
                continue;
            }
            String docName = filename.replaceAll("\\.md$", "");
            String text = read(resource);
            List<KbChunk> chunks = split(docName, text);
            for (KbChunk chunk : chunks) {
                chunkMapper.insert(chunk);
            }
            total += chunks.size();
            docs.add(docName + "(" + chunks.size() + ")");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docs", docs);
        result.put("chunks", total);
        return result;
    }

    /** 按「## 」切分，每段自带条款标题 */
    private List<KbChunk> split(String docName, String text) {
        List<KbChunk> chunks = new ArrayList<>();
        String[] parts = text.split("(?m)^##\\s+");
        int index = 0;
        for (int i = 1; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.isEmpty()) {
                continue;
            }
            int lineEnd = part.indexOf('\n');
            String heading = lineEnd > 0 ? part.substring(0, lineEnd).trim() : part;
            String body = lineEnd > 0 ? part.substring(lineEnd + 1).trim() : "";

            KbChunk chunk = new KbChunk();
            chunk.setDocName(docName);
            chunk.setHeading(heading);
            chunk.setChunkIndex(index++);
            chunk.setContent(heading + "\n" + body);
            chunks.add(chunk);
        }
        return chunks;
    }

    private String read(Resource resource) throws Exception {
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
