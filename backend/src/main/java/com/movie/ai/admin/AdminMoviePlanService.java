package com.movie.ai.admin;

import com.movie.entity.Screening;
import com.movie.mapper.ScreeningMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 上片的排片预演与落库。
 *
 * <p>预演阶段只算不写：先找空档；如果影厅已被旧片占满，可把「没有订单、尚未开场」的
 * 旧场次让给新片，并在预览里列出替换清单。确认后先删旧场、再写新场，整个过程在同一事务里。</p>
 */
@Service
@RequiredArgsConstructor
public class AdminMoviePlanService {

    /** 与现有场次生成器保持一致的影厅与座位数 */
    public static final Map<String, Integer> HALLS = new LinkedHashMap<>();
    private static final LocalTime[] SLOT_TIMES = {
            LocalTime.of(9, 30), LocalTime.of(13, 0), LocalTime.of(16, 0),
            LocalTime.of(19, 0), LocalTime.of(21, 30)
    };
    private static final int CLEANUP_MINUTES = 30;
    private static final int MAX_DAYS = 260;

    static {
        HALLS.put("1号厅", 80);
        HALLS.put("2号厅", 100);
        HALLS.put("3号厅", 120);
        HALLS.put("4号厅", 90);
        HALLS.put("5号厅", 60);
        HALLS.put("IMAX厅", 200);
        HALLS.put("VIP厅", 30);
    }

    private final JdbcTemplate jdbcTemplate;
    private final ScreeningMapper screeningMapper;

    public record Slot(LocalDate date, String hall, LocalDateTime start, LocalDateTime end,
                       BigDecimal price, int seats, Integer replaceScreeningId) {
    }

    public record Replacement(Integer screeningId, String movieTitle, String hall, LocalDateTime start) {
    }

    public record Plan(List<Slot> slots, int totalDays, int missedDays,
                       List<Replacement> replacements) {
    }

    private record Existing(Integer id, String hall, LocalDateTime start, LocalDateTime end, String title) {
    }

    /**
     * 生成排片草案。
     *
     * @param replaceOld 没有空档时，是否允许替换无订单的旧场次
     */
    public Plan plan(LocalDate start, LocalDate end, int duration, List<String> halls,
                     int perDay, BigDecimal price, boolean replaceOld) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("开画日和下线日不能为空");
        }
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("下线日不能早于开画日");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_DAYS) {
            throw new IllegalArgumentException("排片跨度最多 " + MAX_DAYS + " 天");
        }
        if (duration < 40 || duration > 300) {
            throw new IllegalArgumentException("片长需在 40～300 分钟之间");
        }
        List<String> hallList = normalizeHalls(halls);
        int maxPerDay = hallList.size() * SLOT_TIMES.length;
        if (perDay < 1 || perDay > maxPerDay) {
            throw new IllegalArgumentException("每天场次需在 1～" + maxPerDay + " 之间");
        }
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("票价必须大于 0");
        }
        BigDecimal finalPrice = price.setScale(2, RoundingMode.HALF_UP);

        List<Existing> existing = loadExisting(start, end.plusDays(1));
        Set<Integer> ordered = loadOrderedScreeningIds();
        Map<String, List<LocalDateTime[]>> occupancy = buildOccupancy(existing);
        Set<Integer> replacedIds = new HashSet<>();
        List<Slot> slots = new ArrayList<>();
        List<Replacement> replacements = new ArrayList<>();
        int missedDays = 0;

        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            int created = 0;
            for (int i = 0; i < perDay; i++) {
                Slot slot = pick(date, i, duration, hallList, occupancy,
                        finalPrice, replaceOld, existing, ordered, replacedIds);
                if (slot == null) {
                    break;
                }
                slots.add(slot);
                occupancy.computeIfAbsent(slot.hall(), key -> new ArrayList<>())
                        .add(new LocalDateTime[]{slot.start(), slot.end()});
                if (slot.replaceScreeningId() != null) {
                    Existing victim = findById(existing, slot.replaceScreeningId());
                    replacements.add(new Replacement(slot.replaceScreeningId(),
                            victim == null ? "旧场次" : victim.title(), slot.hall(), slot.start()));
                }
                created++;
            }
            if (created == 0) {
                missedDays++;
            }
        }
        return new Plan(slots, (int) days, missedDays, replacements);
    }

    /** 提交前删除被替换的旧场次；有订单或已开场的不会被删 */
    public int deleteReplacements(List<Replacement> replacements) {
        if (replacements == null || replacements.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (Replacement replacement : replacements) {
            Integer rows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM orders WHERE screening_id = ?", Integer.class,
                    replacement.screeningId());
            if (rows != null && rows > 0) {
                continue;
            }
            deleted += jdbcTemplate.update(
                    "DELETE FROM screenings WHERE id = ? AND start_time > NOW()", replacement.screeningId());
        }
        return deleted;
    }

    /** 提交前重新校验一次空档，返回仍然可用的场次 */
    public List<Slot> filterFree(List<Slot> slots) {
        if (slots == null || slots.isEmpty()) {
            return List.of();
        }
        LocalDate min = slots.get(0).date();
        LocalDate max = slots.get(0).date();
        for (Slot slot : slots) {
            if (slot.date().isBefore(min)) {
                min = slot.date();
            }
            if (slot.date().isAfter(max)) {
                max = slot.date();
            }
        }
        Map<String, List<LocalDateTime[]>> occupancy = loadOccupancy(min, max.plusDays(1));
        List<Slot> free = new ArrayList<>();
        for (Slot slot : slots) {
            if (isFree(occupancy, slot.hall(), slot.start(), slot.end())) {
                free.add(slot);
                occupancy.computeIfAbsent(slot.hall(), key -> new ArrayList<>())
                        .add(new LocalDateTime[]{slot.start(), slot.end()});
            }
        }
        return free;
    }

    /** 批量写入场次，返回实际写入条数 */
    public int insertSlots(Integer movieId, List<Slot> slots) {
        int inserted = 0;
        for (Slot slot : slots) {
            Screening screening = new Screening();
            screening.setMovieId(movieId);
            screening.setHallNumber(slot.hall());
            screening.setStartTime(slot.start());
            screening.setEndTime(slot.end());
            screening.setShowDate(slot.start());
            screening.setPrice(slot.price());
            screening.setTotalSeats(slot.seats());
            screening.setRemainingSeats(slot.seats());
            screening.setStatus("AVAILABLE");
            screening.setVersion(1);
            screeningMapper.insert(screening);
            inserted++;
        }
        return inserted;
    }

    private Slot pick(LocalDate date, int showIndex, int duration, List<String> halls,
                      Map<String, List<LocalDateTime[]>> occupancy, BigDecimal price,
                      boolean replaceOld, List<Existing> existing, Set<Integer> ordered,
                      Set<Integer> replacedIds) {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < SLOT_TIMES.length; i++) {
            LocalTime time = SLOT_TIMES[i];
            LocalDateTime start = LocalDateTime.of(date, time);
            if (start.isBefore(now)) {
                continue;
            }
            LocalDateTime end = start.plusMinutes(duration + CLEANUP_MINUTES);
            for (int h = 0; h < halls.size(); h++) {
                String hall = halls.get((showIndex + h) % halls.size());
                if (isFree(occupancy, hall, start, end)) {
                    return new Slot(date, hall, start, end, price,
                            HALLS.getOrDefault(hall, 80), null);
                }
                if (!replaceOld) {
                    continue;
                }
                Existing victim = findVictim(existing, ordered, replacedIds, hall, start, end, now);
                if (victim != null) {
                    removeInterval(occupancy, hall, victim.start(), victim.end());
                    replacedIds.add(victim.id());
                    return new Slot(date, hall, start, end, price,
                            HALLS.getOrDefault(hall, 80), victim.id());
                }
            }
        }
        return null;
    }

    /** 找一场可让位的旧片：同厅、时间重叠、无订单、尚未开场、未被替换过 */
    private Existing findVictim(List<Existing> existing, Set<Integer> ordered, Set<Integer> replacedIds,
                                String hall, LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        Existing best = null;
        for (Existing item : existing) {
            if (!hall.equals(item.hall()) || ordered.contains(item.id()) || replacedIds.contains(item.id())) {
                continue;
            }
            if (item.start().isBefore(now) || !item.start().isBefore(end) || !start.isBefore(item.end())) {
                continue;
            }
            if (best == null || item.start().isBefore(best.start())) {
                best = item;
            }
        }
        return best;
    }

    private void removeInterval(Map<String, List<LocalDateTime[]>> occupancy, String hall,
                                LocalDateTime start, LocalDateTime end) {
        List<LocalDateTime[]> intervals = occupancy.get(hall);
        if (intervals != null) {
            intervals.removeIf(slot -> slot[0].equals(start) && slot[1].equals(end));
        }
    }

    private Existing findById(List<Existing> existing, Integer id) {
        for (Existing item : existing) {
            if (item.id().equals(id)) {
                return item;
            }
        }
        return null;
    }

    private List<String> normalizeHalls(List<String> halls) {
        if (halls == null || halls.isEmpty()) {
            return List.of("1号厅", "IMAX厅");
        }
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (String raw : halls) {
            String hall = raw == null ? "" : raw.trim();
            if (hall.isBlank()) {
                continue;
            }
            if (!HALLS.containsKey(hall)) {
                throw new IllegalArgumentException("没有这个影厅：" + hall);
            }
            if (seen.add(hall)) {
                result.add(hall);
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("请至少选择一个影厅");
        }
        return result;
    }

    private List<Existing> loadExisting(LocalDate from, LocalDate toExclusive) {
        List<Existing> rows = new ArrayList<>();
        String sql = "SELECT s.id, s.hall_number, s.start_time, s.end_time, m.title "
                + "FROM screenings s LEFT JOIN movies m ON m.id = s.movie_id "
                + "WHERE s.start_time < ? AND s.end_time > ?";
        jdbcTemplate.query(sql, rs -> {
            Timestamp start = rs.getTimestamp("start_time");
            Timestamp end = rs.getTimestamp("end_time");
            if (start == null) {
                return;
            }
            LocalDateTime startTime = start.toLocalDateTime();
            LocalDateTime endTime = end == null ? startTime.plusMinutes(150) : end.toLocalDateTime();
            rows.add(new Existing(rs.getInt("id"), rs.getString("hall_number"),
                    startTime, endTime, rs.getString("title")));
        }, toExclusive.atStartOfDay(), from.atStartOfDay());
        return rows;
    }

    private Set<Integer> loadOrderedScreeningIds() {
        List<Integer> ids = jdbcTemplate.queryForList(
                "SELECT DISTINCT screening_id FROM orders WHERE screening_id IS NOT NULL", Integer.class);
        return new HashSet<>(ids);
    }

    private Map<String, List<LocalDateTime[]>> buildOccupancy(List<Existing> existing) {
        Map<String, List<LocalDateTime[]>> occupancy = new LinkedHashMap<>();
        for (Existing item : existing) {
            occupancy.computeIfAbsent(item.hall(), key -> new ArrayList<>())
                    .add(new LocalDateTime[]{item.start(), item.end()});
        }
        return occupancy;
    }

    private Map<String, List<LocalDateTime[]>> loadOccupancy(LocalDate from, LocalDate toExclusive) {
        Map<String, List<LocalDateTime[]>> occupancy = new LinkedHashMap<>();
        String sql = "SELECT hall_number, start_time, end_time FROM screenings "
                + "WHERE start_time < ? AND end_time > ?";
        jdbcTemplate.query(sql, rs -> {
            String hall = rs.getString("hall_number");
            Timestamp start = rs.getTimestamp("start_time");
            Timestamp end = rs.getTimestamp("end_time");
            if (hall == null || start == null) {
                return;
            }
            LocalDateTime startTime = start.toLocalDateTime();
            LocalDateTime endTime = end == null ? startTime.plusMinutes(150) : end.toLocalDateTime();
            occupancy.computeIfAbsent(hall, key -> new ArrayList<>())
                    .add(new LocalDateTime[]{startTime, endTime});
        }, toExclusive.atStartOfDay(), from.atStartOfDay());
        return occupancy;
    }

    private boolean isFree(Map<String, List<LocalDateTime[]>> occupancy, String hall,
                           LocalDateTime start, LocalDateTime end) {
        for (LocalDateTime[] slot : occupancy.getOrDefault(hall, List.of())) {
            if (start.isBefore(slot[1]) && slot[0].isBefore(end)) {
                return false;
            }
        }
        return true;
    }
}
