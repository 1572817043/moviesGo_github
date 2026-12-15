package com.movie.ai.service;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 模型不可用时的兜底回答：按关键词给出平台规则，保证接口不空白、不报错。
 * 只用固定文案，不查库也不调模型——它存在的意义就是“模型挂了也能说话”。
 */
@Service
public class AgentFallbackService {

    private static final String PREFIX = "AI 助手暂时连不上模型服务，先按平台规则回答你：\n";

    private static final String SUFFIX = "\n等模型恢复后，可以继续问具体场次和座位。";

    public String answer(String message, List<Map<String, Object>> steps) {
        String text = message == null ? "" : message;
        StringBuilder body = new StringBuilder();

        if (contains(text, "退票", "退款", "退得了", "能退", "不想看了")) {
            body.append("退票规则：开场前 24 小时以上免手续费、全额原路退回；开场前 2–24 小时收票面 10%；")
                    .append("开场前 30 分钟–2 小时收 30%；开场前 30 分钟内不支持退票。")
                    .append("已改签的订单不再支持退票。");
        } else if (contains(text, "改签", "换场", "换个时间")) {
            body.append("改签规则：开场前 2 小时以上可改签同一影片的其他场次，每单限一次；")
                    .append("新场次票价高于原票需补差价，低于原票差额原路退回；改签后不再支持退票。");
        } else if (contains(text, "发票", "开票", "报销")) {
            body.append("发票：在「个人中心 → 我的订单」里点「申请电子发票」，填写个人或单位抬头（单位需税号）与邮箱；")
                    .append("提交后在管理端开具，开具后会收到站内通知。");
        } else if (contains(text, "儿童", "小孩", "亲子", "孩子")) {
            body.append("儿童票：亲子场（09:00–20:00 的动画/家庭场次）可在选座页购买儿童票，票价五折、一人一座；")
                    .append("普通场次不售儿童票。1.3 米以下免票不占座的情形需到现场窗口办理。");
        } else if (contains(text, "会员", "折扣", "等级", "积分")) {
            body.append("会员：累计消费满 1000 元升银卡（95 折）、满 3000 元升金卡（9 折），折扣在下单时自动抵扣；")
                    .append("注册会发新人优惠券，可在选座页选择使用。");
        } else if (contains(text, "订单", "我的票", "买过", "取票")) {
            body.append("订单和取票码在「个人中心 → 我的订单」查看：支付成功后生成 8 位取票码，")
                    .append("开场前可在订单卡片上出示；退款进度也在同一页。");
        } else if (contains(text, "场次", "今天", "明天", "几点", "还有座", "余座")) {
            body.append("实时场次和余座现在查不了（模型服务异常）。可以先去首页「正在热映」选片，")
                    .append("进入详情页看排片，选座页的余座是实时数据。");
        } else if (contains(text, "推荐", "看什么", "适合我")) {
            body.append("个性化推荐暂时不可用。首页「正在热映」按热度和口碑排序，")
                    .append("也可以按类型筛选；登录后详情页会显示与你口味的匹配度。");
        } else {
            body.append("常见问题：退票按开场时间收 0–30% 手续费；改签限同影片一次、多退少补；")
                    .append("发票在订单页申请；亲子场可买五折儿童票。具体场次和余座请到影片详情页查看。");
        }

        if (steps != null && !steps.isEmpty()) {
            Object summary = steps.get(steps.size() - 1).get("summary");
            if (summary != null && !String.valueOf(summary).isBlank()) {
                body.append("\n刚才已查到：").append(summary).append("。");
            }
        }
        return PREFIX + body + SUFFIX;
    }

    private boolean contains(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
