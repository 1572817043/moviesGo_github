package com.movie.ai.compliance;

/**
 * 生成式 AI 合规常量与统一口径。
 *
 * 依据：
 * - 《生成式人工智能服务管理暂行办法》(2023-08-15) 第 4/10/11/12/14/15 条
 * - 《人工智能生成合成内容标识办法》(2025-09-01) 第 4 条：文本需在起始/末尾/显著位置标注
 * - 《互联网信息服务算法推荐管理规定》第 17 条：用户可选择关闭个性化推荐
 */
public final class AiCompliance {

    private AiCompliance() {
    }

    /** 显式标识文案：所有生成式接口的返回体与界面都要带上 */
    public static final String LABEL = "内容由 AI 生成，仅供参考";

    /** 界面短标识 */
    public static final String BADGE = "AI 生成";

    /** 对话与生成内容日志保留天数（不少于 6 个月） */
    public static final int RETENTION_DAYS = 180;

    /** 单次输入上限（字符） */
    public static final int MAX_INPUT_CHARS = 200;

    /** 拒绝回答的统一话术 */
    public static final String REFUSAL = "抱歉，这个问题涉及不适宜内容，我无法回答。你可以换个说法，或联系人工客服处理。";
}
