package com.movie.controller;

import com.movie.common.Result;
import com.movie.dto.RecommendItem;
import com.movie.entity.User;
import com.movie.service.RecommendScorer;
import com.movie.service.RecommendService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/recommendations")
@RequiredArgsConstructor
public class RecommendController {

    private final RecommendService recommendService;

    /**
     * 首页推荐。
     *
     * @param genres 冷启动引导选择的类型，逗号分隔（如「科幻,悬疑」），仅在没有足够历史时生效
     */
    @GetMapping
    public Result<List<RecommendItem>> list(@RequestParam(defaultValue = "12") int limit,
                                            @RequestParam(defaultValue = "true") boolean personalized,
                                            @RequestParam(required = false) String genres,
                                            HttpSession session) {
        User user = (User) session.getAttribute("user");
        int userId = user == null ? 0 : user.getId();
        return Result.success(recommendService.recommend(userId, Math.min(limit, 30),
                personalized, parseGenres(genres)));
    }

    /** 算法数据规模，用于论文/答辩展示 */
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        return Result.success(recommendService.stats());
    }

    /**
     * 离线评估：留一法。把 holdout 从该用户历史中移除，再看它能否进入 Top-N。
     * 仅管理员可调用，供 scripts/eval_recommend.py 批量跑指标。
     */
    @GetMapping("/eval")
    public Result<List<RecommendItem>> eval(@RequestParam int userId,
                                            @RequestParam int holdout,
                                            @RequestParam(defaultValue = "8") int limit,
                                            @RequestParam(defaultValue = "hybrid") String mode,
                                            HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null || !"admin".equals(user.getRole())) {
            return Result.error(403, "仅管理员可调用评估接口");
        }
        RecommendScorer.Mode parsed;
        try {
            parsed = RecommendScorer.Mode.valueOf(mode.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Result.error(400, "未知算法模式：" + mode);
        }
        return Result.success(recommendService.evalRank(userId, holdout, Math.min(limit, 30), parsed));
    }

    private List<String> parseGenres(String genres) {
        if (genres == null || genres.isBlank()) {
            return List.of();
        }
        return Arrays.stream(genres.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .limit(5)
                .toList();
    }
}
