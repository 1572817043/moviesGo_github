package com.movie.ai.service;

import com.movie.entity.Screening;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话级实体记忆：记住最近聊过的影片、日期与场次编号。
 *
 * <p>为什么需要它：每轮请求只把 6 条纯文本历史送给模型，上一轮工具查到的
 * screeningId 并不在历史里。用户接着说“就第一场”“第二场几张”，模型只能重新查，
 * 既慢又可能查到别的场次。这里把结构化结果留 30 分钟，下一轮以极短文本注入提示词。</p>
 *
 * <p>只存展示所需的字段，不存用户信息；过期惰性清理，容量有上限。</p>
 */
@Service
public class AgentSessionMemory {

    private static final long TTL_MS = 30 * 60 * 1000L;
    private static final int MAX_SESSIONS = 2000;
    private static final int MAX_SCREENINGS = 3;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final Map<String, Memory> store = new ConcurrentHashMap<>();

    /** 单个会话的实体快照，字段全部可空，按需覆盖 */
    public static class Memory {
        Integer movieId;
        String movieTitle;
        LocalDate date;
        String dateLabel = "";
        final List<ScreeningItem> screenings = new ArrayList<>();
        String draftTitle;
        Integer draftScreeningId;
        int draftCount;
        long updatedAt;
    }

    private record ScreeningItem(Integer screeningId, LocalDateTime startAt, String hall, Integer remaining) {
    }

    /** 搜索只命中一部影片时记下来，用户接着说“那部”就不用再搜 */
    public void rememberMovie(String key, Integer movieId, String title) {
        if (key == null || movieId == null || movieId <= 0) {
            return;
        }
        Memory memory = touch(key);
        memory.movieId = movieId;
        memory.movieTitle = title;
    }

    /** 记录某部影片某天的场次；当天没场次时传最近可看的场次，日期随之取实际日期 */
    public void rememberScreenings(String key, Integer movieId, String title,
                                   LocalDate date, String dateLabel, List<Screening> screenings) {
        if (key == null || screenings == null || screenings.isEmpty()) {
            return;
        }
        Memory memory = touch(key);
        if (movieId != null && movieId > 0) {
            memory.movieId = movieId;
            memory.movieTitle = title;
        }
        memory.date = date;
        memory.dateLabel = dateLabel == null ? "" : dateLabel;
        memory.screenings.clear();
        memory.screenings.addAll(pickUpcoming(screenings));
    }

    public void rememberDraft(String key, Integer screeningId, String title, int count) {
        if (key == null || screeningId == null || screeningId <= 0) {
            return;
        }
        Memory memory = touch(key);
        memory.draftScreeningId = screeningId;
        memory.draftTitle = title;
        memory.draftCount = count;
    }

    /** 生成注入 system prompt 的短文本；没有可用记忆时返回空串 */
    public String prompt(String key) {
        if (key == null) {
            return "";
        }
        Memory memory = store.get(key);
        if (memory == null) {
            return "";
        }
        if (System.currentTimeMillis() - memory.updatedAt > TTL_MS) {
            store.remove(key);
            return "";
        }

        List<ScreeningItem> alive = memory.screenings.stream()
                .filter(item -> item.startAt() != null && item.startAt().isAfter(LocalDateTime.now()))
                .limit(MAX_SCREENINGS)
                .toList();
        if (memory.movieTitle == null && alive.isEmpty() && memory.draftScreeningId == null) {
            return "";
        }

        StringBuilder text = new StringBuilder("【上一轮已查到的实体】");
        if (memory.movieTitle != null) {
            text.append("当前影片：《").append(memory.movieTitle).append("》");
            if (memory.movieId != null) {
                text.append("（movieId=").append(memory.movieId).append("）");
            }
            text.append("；");
        }
        if (memory.date != null) {
            text.append("最近查询日期：").append(memory.date);
            if (!memory.dateLabel.isBlank()) {
                text.append("（").append(memory.dateLabel).append("）");
            }
            text.append("；");
        }
        if (!alive.isEmpty()) {
            text.append("场次：");
            for (int i = 0; i < alive.size(); i++) {
                ScreeningItem item = alive.get(i);
                text.append(i + 1).append(") ").append(item.startAt().format(TIME_FMT))
                        .append(" ").append(item.hall())
                        .append("（screeningId=").append(item.screeningId());
                if (item.remaining() != null) {
                    text.append("，余").append(item.remaining());
                }
                text.append("）；");
            }
            text.append("用户说“第一场/第二场/就这个”时，直接引用对应 screeningId，不要重新询问片名或日期；");
        } else if (memory.date != null) {
            text.append("上述日期的场次已开场或已失效，需要重新查询；");
        }
        if (memory.draftScreeningId != null) {
            text.append("上一份草稿：").append(memory.draftTitle == null ? "" : memory.draftTitle)
                    .append(" × ").append(memory.draftCount).append(" 张（screeningId=")
                    .append(memory.draftScreeningId).append("）；");
        }
        text.append("本段只用于理解指代：用户重新问某片某天的场次、余座或票价时，仍须调用工具查实时数据。");
        return text.toString();
    }

    public void clear(String key) {
        if (key != null) {
            store.remove(key);
        }
    }

    private Memory touch(String key) {
        long now = System.currentTimeMillis();
        if (store.size() > MAX_SESSIONS) {
            store.entrySet().removeIf(entry -> now - entry.getValue().updatedAt > TTL_MS);
            if (store.size() > MAX_SESSIONS) {
                store.clear();
            }
        }
        Memory memory = store.computeIfAbsent(key, k -> new Memory());
        memory.updatedAt = now;
        return memory;
    }

    private List<ScreeningItem> pickUpcoming(List<Screening> screenings) {
        List<ScreeningItem> items = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (Screening screening : screenings) {
            if (screening.getStartTime() == null || !screening.getStartTime().isAfter(now)) {
                continue;
            }
            items.add(new ScreeningItem(screening.getId(), screening.getStartTime(),
                    screening.getHallNumber(), screening.getRemainingSeats()));
            if (items.size() >= MAX_SCREENINGS) {
                break;
            }
        }
        return items;
    }
}
