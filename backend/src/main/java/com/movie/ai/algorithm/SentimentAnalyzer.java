package com.movie.ai.algorithm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 中文影评情感分析：基于情感词典 + 否定词翻转 + 程度副词加权。
 *
 * <p>与调用大模型不同，这里是完全自实现的算法，不依赖任何外部服务：
 * <ol>
 *   <li>最大匹配：把评论与情感词典做子串匹配，长词优先（避免"不难看"被"难看"吃掉）</li>
 *   <li>否定处理：词前 4 个字内出现否定词则极性取反（"不好看"判为负面）</li>
 *   <li>程度加权：词前出现程度副词时按档位缩放（"非常好看" &gt; "好看" &gt; "还有点好看"）</li>
 *   <li>聚合：按命中的情感词个数求平均强度，落在 [-1.8, 1.8]，再按阈值三分</li>
 * </ol>
 */
public final class SentimentAnalyzer {

    public enum Polarity {
        positive, neutral, negative
    }

    /**
     * @param score  平均情感强度，正为正面、负为负面
     * @param hits   命中的情感词个数
     * @param detail 命中的词及其加权结果，便于解释
     */
    public record Result(double score, int hits, int positiveHits, int negativeHits,
                         Polarity polarity, List<Map<String, Object>> detail) {
    }

    /** 词典：词 → 基础强度（1.0 为常规，0.6 表示语气偏弱） */
    private static final Map<String, Double> POSITIVE = new LinkedHashMap<>();
    private static final Map<String, Double> NEGATIVE = new LinkedHashMap<>();

    /** 否定词：出现在情感词之前时翻转极性 */
    private static final String[] NEGATIONS = {
            "不太", "不够", "不怎么", "不是", "不算", "不", "没有", "没能", "没",
            "毫无", "毫不", "并非", "无法", "未", "别", "勿"
    };

    /** 程度副词：词 → 放大系数 */
    private static final Map<String, Double> DEGREES = new LinkedHashMap<>();

    /** 词前回溯的最大字数：够覆盖"不是很好看""不得不说"这类 4~6 字结构 */
    private static final int CONTEXT = 6;

    /** 分句标点：否定与程度只在本小句内生效，避免"还不错，值得一看"被前一句的"不"误伤 */
    private static final String PUNCT = "，。！？、；：,.!?;:";

    /** 词长度倒序，保证最大匹配 */
    private static final List<String> TERMS = new ArrayList<>();

    static {
        // —— 正面词 ——
        put(POSITIVE, 1.0, "好看", "精彩", "震撼", "感动", "惊艳", "出色", "优秀", "完美", "扎实",
                "细腻", "高级", "治愈", "温暖", "真实", "自然", "流畅", "紧凑", "过瘾", "耐看",
                "有趣", "幽默", "好笑", "搞笑", "感人", "动人", "真诚", "用心", "诚意", "惊喜",
                "亮眼", "出彩", "带感", "成熟", "稳重", "克制", "饱满", "立体", "鲜活", "深刻",
                "有深度", "有想法", "有诚意", "有质感", "有张力", "好评", "推荐", "值得", "满意",
                "喜欢", "爱了", "上头", "圈粉", "封神", "神作", "佳作", "经典", "巅峰", "天花板",
                "带劲", "解压", "享受", "舒服", "泪目", "热血",
                "打动", "立体", "完成度", "在线", "立住", "实拍", "气势", "合适", "可爱", "稳",
                "共鸣", "代入感", "不俗", "高级感", "加分", "亮点", "撑住", "走心", "有笑有泪",
                "漂亮", "讲究", "说服力", "群像", "辨识度", "意义", "开心", "完整", "沉稳",
                "精准", "到位", "别致", "难忘", "立体感", "有味道");
        put(POSITIVE, 1.2, "值回票价", "不虚此行");
        put(POSITIVE, 0.6, "不错", "还行", "可以", "凑合", "及格", "过得去", "挺好笑", "蛮好");

        // —— 负面词 ——
        put(NEGATIVE, 1.0, "难看", "无聊", "拖沓", "尴尬", "出戏", "生硬", "俗套", "老套", "空洞",
                "单薄", "混乱", "崩坏", "烂片", "糟糕", "失望", "难听", "吵闹", "沉闷", "敷衍",
                "油腻", "廉价", "山寨", "割裂", "莫名其妙", "不知所云", "莫名其妙", "拉胯", "翻车",
                "注水", "逻辑不通", "强行", "硬凑", "尬演", "面瘫", "浮夸", "做作", "套路", "审美疲劳",
                "看不下去", "浪费时间", "退钱", "烂尾", "拉低", "劝退", "煎熬", "难熬", "灾难",
                "跳戏", "出戏感", "照搬", "五毛", "假大空", "侮辱智商", "催眠", "睡着",
                "说教", "压抑", "舞台剧感", "低幼", "堆特效", "太长", "太慢", "前松后紧",
                "不及格", "用力过猛", "中规中矩", "一般般", "眼睛累", "看着累", "灰暗",
                "删掉", "拖时间", "臭长",
                "流水账", "重复", "闹腾", "煽情", "冗长", "平淡", "平庸", "潦草", "脸谱化",
                "刻板", "节奏慢", "有点散", "太散", "结构散");
        put(NEGATIVE, 0.6, "一般", "平平", "普通", "勉强", "差点意思", "欠佳", "遗憾");

        put(DEGREES, 1.8, "极其", "极度", "非常", "十分", "特别", "格外", "尤其", "无比", "万分", "太", "超", "巨");
        put(DEGREES, 1.3, "很", "挺", "真", "相当", "蛮", "比较", "够");
        put(DEGREES, 0.6, "有点", "有些", "稍微", "稍稍", "略", "稍", "一点", "一点点");

        TERMS.addAll(POSITIVE.keySet());
        TERMS.addAll(NEGATIVE.keySet());
        // 去重后按长度倒序，长词优先匹配
        List<String> unique = new ArrayList<>();
        for (String t : TERMS) {
            if (!unique.contains(t)) {
                unique.add(t);
            }
        }
        unique.sort(Comparator.comparingInt(String::length).reversed());
        TERMS.clear();
        TERMS.addAll(unique);
    }

    private static void put(Map<String, Double> map, double weight, String... words) {
        for (String w : words) {
            map.putIfAbsent(w, weight);
        }
    }

    private SentimentAnalyzer() {
    }

    public static Result analyze(String text) {
        List<Map<String, Object>> detail = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return new Result(0, 0, 0, 0, Polarity.neutral, detail);
        }
        String content = text.replaceAll("\\s+", "");
        boolean[] used = new boolean[content.length()];

        double sum = 0;
        int hits = 0;
        int posHits = 0;
        int negHits = 0;

        for (String term : TERMS) {
            int from = 0;
            while (true) {
                int idx = content.indexOf(term, from);
                if (idx < 0) {
                    break;
                }
                from = idx + term.length();
                if (overlaps(used, idx, term.length())) {
                    continue;
                }
                Double base = POSITIVE.containsKey(term) ? POSITIVE.get(term) : NEGATIVE.get(term);
                double weight = base == null ? 1.0 : base;
                boolean positive = POSITIVE.containsKey(term);

                String rawContext = content.substring(Math.max(0, idx - CONTEXT), idx);
                String clause = lastClause(rawContext);
                boolean negated = containsNegation(clause, rawContext);
                double degree = degreeWeight(clause);

                double delta = (positive ? 1 : -1) * weight * degree;
                if (negated) {
                    delta = -delta;
                }
                sum += delta;
                hits++;
                if (delta > 0) {
                    posHits++;
                } else {
                    negHits++;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("term", term);
                item.put("delta", round(delta));
                if (negated) {
                    item.put("negated", true);
                }
                if (degree != 1.0) {
                    item.put("degree", degree);
                }
                detail.add(item);
                mark(used, idx, term.length());
            }
        }

        if (hits == 0) {
            return new Result(0, 0, 0, 0, Polarity.neutral, detail);
        }
        double score = sum / hits;
        Polarity polarity = score >= 0.35 ? Polarity.positive
                : score <= -0.35 ? Polarity.negative : Polarity.neutral;
        return new Result(round(score), hits, posHits, negHits, polarity, detail);
    }

    /** 把平均情感强度映射成 0~100 的口碑分，正面约 50 分以上 */
    public static int toScore100(double avg) {
        return (int) Math.round(50 + 50 * Math.tanh(avg));
    }

    private static boolean overlaps(boolean[] used, int from, int len) {
        for (int i = from; i < from + len && i < used.length; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    private static void mark(boolean[] used, int from, int len) {
        for (int i = from; i < from + len && i < used.length; i++) {
            used[i] = true;
        }
    }

    /** "不得不""不能不"这类固定搭配里的"不"不表示否定 */
    private static final String[] IDIOMS = {"不得不", "不能不", "不由得", "不禁", "不觉", "不料"};

    /** 只保留最后一个标点之后的部分，让否定、程度都限制在本小句内 */
    private static String lastClause(String context) {
        int cut = -1;
        for (int i = 0; i < context.length(); i++) {
            if (PUNCT.indexOf(context.charAt(i)) >= 0) {
                cut = i;
            }
        }
        return cut < 0 ? context : context.substring(cut + 1);
    }

    /** 本小句内出现否定词即翻转；固定搭配（"不得不"）里的"不"要排除 */
    private static boolean containsNegation(String clause, String rawContext) {
        for (String idiom : IDIOMS) {
            if (rawContext.contains(idiom)) {
                return false;
            }
        }
        for (String negation : NEGATIONS) {
            if (clause.contains(negation)) {
                return true;
            }
        }
        return false;
    }

    private static double degreeWeight(String context) {
        double best = 1.0;
        for (Map.Entry<String, Double> entry : DEGREES.entrySet()) {
            if (context.endsWith(entry.getKey())) {
                best = Math.max(best, entry.getValue());
            }
        }
        return best;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
