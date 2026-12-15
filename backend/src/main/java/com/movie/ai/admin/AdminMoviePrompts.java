package com.movie.ai.admin;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 管理端「AI 上片」的提示词与工具声明。
 * 与用户端购票助手完全隔离：这里只做影片资料补全和排片草案，不碰订单与用户数据。
 */
public final class AdminMoviePrompts {

    private AdminMoviePrompts() {
    }

    public static final List<Map<String, Object>> TOOLS = List.of(
            tool("search_movie_online",
                    "在豆瓣搜索影片，返回候选条目（片名、年份、海报、豆瓣编号）。管理员只说了片名时先调用它。",
                    Map.of("keyword", Map.of("type", "string", "description", "片名，可带年份")),
                    List.of("keyword")),
            tool("get_movie_detail",
                    "读取一部影片的完整资料：导演、主演、类型、片长、上映日期、简介、海报与预告片。"
                            + "必须先用 search_movie_online 拿到 subjectId。",
                    Map.of("subjectId", Map.of("type", "string", "description", "豆瓣条目编号")),
                    List.of("subjectId")),
            tool("create_movie_draft",
                    "生成上片草案：下载海报、后台抓预告片、按影厅占用算出具体场次。只生成预览，不写数据库。"
                            + "管理员确认后再由前端提交。同名且仍在档期的影片会被拒绝，避免重复上架。",
                    Map.of(
                            "subjectId", Map.of("type", "string", "description", "豆瓣条目编号"),
                            "releaseDate", Map.of("type", "string", "description", "上映日期 yyyy-MM-dd，以管理员口述为准"),
                            "price", Map.of("type", "number", "description", "票价，默认 45"),
                            "halls", Map.of("type", "array", "items", Map.of("type", "string"),
                                    "description", "参与排片的影厅，如 [\"1号厅\",\"IMAX厅\"]；默认 1号厅 + IMAX厅"),
                            "showsPerDay", Map.of("type", "integer", "description", "每天场次，默认 2"),
                            "duration", Map.of("type", "integer", "description", "片长（分钟），默认用豆瓣资料，缺失时 120"),
                            "runStart", Map.of("type", "string", "description", "本影院开画日 yyyy-MM-dd，默认同上映日期"),
                            "runEnd", Map.of("type", "string", "description", "下线日 yyyy-MM-dd，默认 2027-06-30"),
                            "withTrailer", Map.of("type", "boolean", "description", "是否抓取预告片，默认 true"),
                            "replaceOld", Map.of("type", "boolean",
                                    "description", "影厅排满时是否让无订单的旧场次让位，默认 true；有订单的场次永远不动")
                    ),
                    List.of("subjectId", "releaseDate"))
    );

    public static String systemPrompt() {
        LocalDate today = LocalDate.now();
        return """
                你是影城管理端的「AI 上片助手」。今天是 %s。
                管理员会告诉你某部电影哪天上映，你负责查资料、生成一份上片草案（影片 + 排片），
                交给管理员核对后点「确认上架」。你不能直接写入数据库。

                规则：
                1. 先调用 search_movie_online。先看候选里是否有与管理员说法完全一致（含括号、年份）的一项；有就直接用，不要反问。没有完全一致且候选超过 1 部时，才让管理员选。
                2. 必须调用 get_movie_detail 拿到资料后再 create_movie_draft；导演、主演、片长、简介只能来自工具返回，禁止凭记忆补。
                3. 上映日期以管理员口述为准。管理员没说日期就先问一句，不要拿豆瓣年份或其它日期代替。
                4. 票价、影厅、每天场次没说时用默认：45 元、1号厅 + IMAX厅、每天 2 场，并在回答里说明可以改。管理员说“每个厅各 N 场”时，showsPerDay 要传 N × 影厅数；只说“每天 N 场”则 N 是总数。
                5. 影厅排满时默认允许替换无订单的旧场次，并在回答里说明替换了多少场；有订单的场次永远不会动。管理员明确说“不要动别的片”时，传 replaceOld=false。
                6. 草案生成后，用一两句话说明：片名、排片区间、总场次、海报/预告片状态，并提醒「确认上架」才会真正写入。
                7. 禁止说“已上架”“已完成”。只有前端确认接口返回成功后，页面才会显示上架结果。
                8. 豆瓣查不到或限流时如实说明，建议手动录入或稍后再试，禁止编造资料。
                9. 管理员要改票价、影厅或场次时，重新调用 create_movie_draft 生成新草案，不要口头答应。
                10. 回答用纯文本，不超过 180 字，不提工具名、接口名或内部编号。
                """.formatted(today);
    }

    private static Map<String, Object> tool(String name, String description,
                                            Map<String, Object> properties, List<String> required) {
        return Map.of("type", "function", "function", Map.of(
                "name", name,
                "description", description,
                "parameters", Map.of(
                        "type", "object",
                        "properties", properties,
                        "required", required
                )
        ));
    }
}
