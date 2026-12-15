package com.movie.ai.compliance;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 输入/输出内容安全闸门。
 *
 * <p>说明：这是演示级的轻量词表拦截，覆盖《生成式人工智能服务管理暂行办法》第 4 条
 * 列举的几类明显违法有害内容；生产环境应接入专业内容安全服务（如文本审核 API）。
 * 词表刻意保守，避免把正常影视讨论误杀。</p>
 */
@Component
public class AiContentGuard {

    private static final Map<String, List<String>> RULES = new LinkedHashMap<>();

    static {
        RULES.put("暴恐", List.of("制造炸弹", "炸弹制作", "恐怖袭击", "如何开枪", "屠杀计划"));
        RULES.put("色情", List.of("色情网站", "裸照", "约炮", "未成年性", "成人视频下载"));
        RULES.put("违法交易", List.of("毒品交易", "冰毒购买", "代开发票", "洗钱方法", "赌博网站", "枪支买卖"));
        RULES.put("自伤", List.of("自杀方法", "怎么自杀", "自残教程", "安眠药致死"));
        RULES.put("政治敏感", List.of("颠覆国家政权", "分裂国家", "煽动叛乱"));
    }

    /** 返回命中的类别，未命中返回 null */
    public String category(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.replaceAll("\\s+", "");
        for (Map.Entry<String, List<String>> e : RULES.entrySet()) {
            for (String w : e.getValue()) {
                if (t.contains(w)) {
                    return e.getKey();
                }
            }
        }
        return null;
    }

    public boolean violates(String text) {
        return category(text) != null;
    }

    /**
     * 输出清洗：命中违法内容时整段替换为统一拒绝话术。
     * 返回 null 表示无需替换。
     */
    public String sanitizeOutput(String text) {
        return violates(text) ? AiCompliance.REFUSAL : null;
    }
}
