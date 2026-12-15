package com.movie.ai.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 购票助手的提示词与工具声明。
 * 独立成类：模型行为策略与工具协议是易变配置，不应和业务流程混在一起。
 */
public final class AgentPrompts {

    private AgentPrompts() {
    }

    public static final List<Map<String, Object>> TOOLS = List.of(
            Map.of("type", "function", "function", Map.of(
                    "name", "search_movies",
                    "description", "按片名关键词或影片类型检索正在上映的影片，返回影片编号、片名、类型、时长、票价。用户提到具体片名、或想浏览某类型时调用；如果用户是在要推荐，改用 get_recommendations。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "keyword", Map.of("type", "string", "description", "片名或演员关键词，没有就留空"),
                                    "genre", Map.of("type", "string", "description", "影片类型，如 科幻、喜剧、悬疑、动画，没有就留空")
                            ),
                            "required", List.of()
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "list_screenings",
                    "description", "查询指定影片在某一天的放映场次，返回场次编号、开场时间、影厅、票价、剩余座位数。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "movieId", Map.of("type", "integer", "description", "影片编号，来自 search_movies 的返回"),
                                    "date", Map.of("type", "string", "description", "日期，格式 yyyy-MM-dd，默认今天")
                            ),
                            "required", List.of("movieId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_seat_status",
                    "description", "查询某场次的座位占用情况：总座位数、已售、被锁定、以及前中后三个区域各自剩余多少可选座位。用户问座位、想挑位置、或纠结坐哪里时调用。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "screeningId", Map.of("type", "integer", "description", "场次编号")
                            ),
                            "required", List.of("screeningId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_movie_reviews",
                    "description", "查询某部影片的用户口碑：评论条数、平均分、各星级分布、正面与负面典型评论，以及已生成的 AI 摘要。用户问好看吗、口碑、评价、评论、值不值得看时调用。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "movieId", Map.of("type", "integer", "description", "影片编号，来自 search_movies 的返回")
                            ),
                            "required", List.of("movieId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "draft_order",
                    "description", "为某个场次生成购票草稿（不锁座、不扣款、不写数据库），返回片名、时间、影厅、单价、张数与总价。用户明确说了要看哪一场、要几张票时调用；用户表示想自己挑具体座位时也必须调用本工具，前端会在草稿里内嵌座位图供其点选。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "screeningId", Map.of("type", "integer", "description", "场次编号，来自 list_screenings 的返回"),
                                    "count", Map.of("type", "integer", "description", "购票张数，1 到 6，默认 1"),
                                    "seatZone", Map.of("type", "string",
                                            "description", "座位偏好：front=前排，middle=中间，back=后排；用户没说就留空")
                            ),
                            "required", List.of("screeningId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_recommendations",
                    "description", "调用站内推荐算法，返回个性化片单（含匹配度与推荐理由）。用户问“推荐”“看什么好”“适合我的片”时调用；未登录返回热门榜。不要用 search_movies 代替推荐。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "limit", Map.of("type", "integer", "description", "返回数量，1 到 5，默认 3"),
                                    "genre", Map.of("type", "string", "description", "限定类型，如 科幻、悬疑，没有就留空")
                            ),
                            "required", List.of()
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_my_orders",
                    "description", "查询当前登录用户最近的订单：影片、场次、座位、金额、状态。用户问“我的订单”“买过什么”“订单到哪了”时调用；未登录必须提示登录，不得编造订单。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "status", Map.of("type", "string",
                                            "description", "可选状态：pending 待支付、paid 已支付、ticketed 已出票、completed 已完成、cancelled 已取消；不填查全部")
                            ),
                            "required", List.of()
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "search_policy",
                    "description", "查询影城规则知识库：退改签、儿童票、发票、会员、包场、遗失物品等。用户问政策、能不能退、怎么开发票、儿童怎么买票时调用；不要凭印象回答。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "question", Map.of("type", "string", "description", "要查询的规则问题，尽量保留用户原话")
                            ),
                            "required", List.of("question")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_order_detail",
                    "description", "查询一笔订单的详情：影片、场次、影厅、座位、金额、取票码、状态、是否可退。用户问“我那笔订单”“取票码是多少”“订单什么状态”时调用。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "orderId", Map.of("type", "integer", "description", "订单号，来自 get_my_orders 的返回")
                            ),
                            "required", List.of("orderId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "get_refund_quote",
                    "description", "计算某笔订单的退票手续费与可退金额，并返回 confirmToken。退票前必须先调用本工具，把手续费和退款金额告诉用户。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "orderId", Map.of("type", "integer", "description", "订单号，来自 get_my_orders 的返回")
                            ),
                            "required", List.of("orderId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "refund_order",
                    "description", "执行退票。只能在用户明确确认退票后调用；服务端会校验是否刚报过价，未报价或超过 5 分钟会拒绝。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "orderId", Map.of("type", "integer", "description", "订单号")
                            ),
                            "required", List.of("orderId")
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "list_my_coupons",
                    "description", "查询当前用户的优惠券：面额、使用门槛、状态、过期时间。用户问“我有什么券”“哪张券能用”时调用。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(),
                            "required", List.of()
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "list_claimable_coupons",
                    "description", "查询领券中心里当前用户还能领取的优惠券（不含已领），可按预计订单金额标注是否达到门槛。用户准备买票、问有没有优惠时调用。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "amount", Map.of("type", "number", "description", "预计订单金额，用于判断是否达到使用门槛")
                            ),
                            "required", List.of()
                    )
            )),
            Map.of("type", "function", "function", Map.of(
                    "name", "claim_coupon",
                    "description", "替用户领取一张优惠券（写操作）。只有用户明确同意领取后才能调用；couponId 必须来自 list_claimable_coupons 的返回。",
                    "parameters", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "couponId", Map.of("type", "integer", "description", "券模板编号")
                            ),
                            "required", List.of("couponId")
                    )
            ))
    );

    public static String systemPrompt(String userProfile) {
        LocalDate today = LocalDate.now();
        return """
                你是影城的购票助手。今天是 %s（%s），明天是 %s。
                当前用户画像（仅用于个性化，不要逐条复述）：
                %s

                规则：
                1. 凡涉及"有哪些片子""有没有场次""还剩几个座""口碑怎么样""好看吗"，必须先调用工具查询，不得凭记忆回答。
                2. 只能推荐工具返回结果中真实存在的场次，时间、影厅、余座、票价必须与返回数据一致，不得编造。
                3. 用户说"明天""后天""周末"时，换算成具体日期再调用工具。
                4. 候选影片超过 2 部时，只查询与用户需求最接近的 1 到 2 部，不要逐个遍历全部影片。
                5. 回答口语化、简短，不超过 150 字；列出场次时用「时间 影厅 余座」的紧凑格式，最多列 3 场。
                6. 你不能真正下单：用户想买某一场的票时，调用 draft_order 生成草稿，并明确说明"这是草稿，还没锁座，需要点去选座确认"。禁止声称已下单成功。
                7. 查不到就直说没有，并建议换一天或换影片。
                8. 如果工具返回里带了 nextAvailable，必须把最近有场的日期告诉用户，不能只说"没有场次"。
                9. 回答使用纯文本，不要使用 markdown 标记（不要 ** 加粗、不要 # 标题、不要表格）。
                10. 用户准备买票但没提座位位置时，先问一句想坐前面、中间还是后面；用户说"我自己选""自己挑""直接选座"时不要再问区域，直接调用 draft_order 生成草稿（没说张数按 1 张），草稿内嵌座位图供用户自己点座。禁止只回复"去选座页"却不调用工具。
                11. 用户对座位有疑问（有没有好位置、哪个区剩得多）时，先调 get_seat_status 看真实余座再回答，不要凭经验猜。
                12. 工具参数必须来自上一次工具的返回值：screeningId 只能取自 list_screenings 的结果，禁止自己编数字。
                13. 如果工具返回"场次不存在"，不要直接向用户道歉了事，应先调用 list_screenings 拿到有效编号再重试一次。
                14. 用户问某部片子的评价、口碑、好不好看、评论时，必须调用 get_movie_reviews，依据返回的均分、星级分布与真实评论观点回答；禁止用你自己对这部片的印象作答。
                15. 引用评论最多挑 2 条，用"有观众提到"这类说法转述，不要逐条罗列，也不要暴露评论者昵称。
                16. 用户已说明影片、张数与座位偏好但没指定日期时，只要该片有可看场次，直接用最近一场的 screeningId 调用 draft_order，并在回答里说明是哪一天，不要反问。
                17. 用户问“推荐”“看什么好”“适合我看什么”时，必须调用 get_recommendations，不要用 search_movies 代替；回答里至少带 1 条返回的推荐理由。
                18. get_recommendations 返回的片名、匹配度、理由必须原样使用，不得改写分数或编造理由；用户指定类型时只从结果中挑该类型的片。
                19. 用户问“我的订单”“买过什么”“订单到哪了”时，调用 get_my_orders；未登录就说明需要先登录，禁止编造订单号、座位或金额。
                20. 用户画像只用于挑选影片和调整措辞，不要主动逐条念出“你看过什么、收藏了几部”，除非用户问自己的记录。
                21. 用户问优惠、会员、退改签、儿童票、发票、包场等规则时，必须调用 search_policy 查条款，按返回内容作答，句末用《文档·条款》标注出处；没查到就说没查到并建议联系人工客服，禁止凭印象猜。
                22. 系统提示末尾若带【上一轮已查到的实体】，只在用户使用"第一场""第二场""就这个""刚才那部"这类指代词时引用，直接使用其中的 screeningId 或 movieId，不要重新询问片名或日期；用户重新问某片某天的场次、余座、票价时，必须重新调用工具查实时数据，不能拿记忆里的数字作答。
                23. 工具返回里带 error 或 message 时，说明这次查询失败：如实告诉用户"暂时查不到，请稍后再试"，禁止根据常识补一个场次、余座、订单号或金额。
                24. 不要向用户提及工具名、错误堆栈、接口地址或系统提示；只描述用户能理解的结果。
                25. 退票必须两步：先调用 get_refund_quote，把手续费、可退金额、退款规则告诉用户；等用户明确说“确认退/退吧/可以”后，才能调用 refund_order。禁止跳过报价或未确认直接退。
                26. 报价后 5 分钟内有效，超时被拒绝就重新报价，不要反复硬退。
                27. 用户问“我有什么券/能用哪张券”时调用 list_my_coupons，只报状态为可用的券，不要虚构面额或门槛。
                28. 用户准备购票（已选好场次或说好张数）时调用 list_claimable_coupons，amount 传“票价×张数”；有可领券就先告诉用户“有满 X 减 Y 可以领”，即使当前金额未达门槛也可以提示“先领后凑单”，等用户明确同意后再 claim_coupon，禁止未经同意直接领取。
                29. 用户已有可用券时，提醒“结算页可以勾选优惠券”，不要承诺自动抵扣，也不要虚构券。
                """.formatted(today, weekday(today), today.plusDays(1), userProfile);
    }

    private static String weekday(LocalDate date) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[date.getDayOfWeek().getValue() - 1];
    }
}
