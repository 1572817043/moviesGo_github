package com.movie.util;

import com.movie.entity.Movie;
import com.movie.entity.Screening;
import com.movie.mapper.ScreeningMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 场次生成器。
 *
 * <p>只给「档期内」的影片排片（{@code run_start <= 当天 <= run_end}），
 * 排片按影厅时间轴分配，同厅场次之间留 30 分钟清场时间，不再出现时间重叠。
 * 已下映影片不生成任何场次，详情页只保留资料与影评。</p>
 */
@Component
public class ScreeningDataGenerator implements CommandLineRunner {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ScreeningMapper screeningMapper;

    @Autowired
    private RunWindowPlanner runWindowPlanner;

    private static final boolean SHOULD_GENERATE = true;

    /**
     * 从当天起往后排多少天。默认 230 天（约到 2027 年 7 月初），覆盖答辩周期；
     * 可通过环境变量 SCREENING_DAYS 或 app.screening.days 覆盖。
     */
    @Value("${app.screening.days:230}")
    private int daysToGenerate;

    private final String[] halls = { "1号厅", "2号厅", "3号厅", "4号厅", "5号厅", "IMAX厅", "VIP厅" };
    private final int[] seats = { 80, 100, 120, 90, 60, 200, 30 };
    private final LocalTime[] timeSlots = {
        LocalTime.of(9, 30),
        LocalTime.of(13, 0),
        LocalTime.of(16, 0),
        LocalTime.of(19, 0),
        LocalTime.of(21, 30),
    };

    /** 同一影厅两场之间至少留出的清场分钟数 */
    private static final int CLEANUP_MINUTES = 30;
    /** 单日场次上限，避免一天排到 35 场显得像机器刷的 */
    private static final int MAX_SCREENINGS_PER_DAY = 30;

    @Override
    public void run(String... args) {
        if (!SHOULD_GENERATE) {
            System.out.println("[ScreeningGenerator] 跳过场次数据生成");
            return;
        }

        System.out.println("[ScreeningGenerator] 开始迁移表结构...");
        migrateTable();

        LocalDate today = LocalDate.now();
        List<Movie> movies = runWindowPlanner.assign(today);
        if (movies.isEmpty()) {
            System.out.println("[ScreeningGenerator] 没有电影数据，跳过场次生成");
            return;
        }

        System.out.println("[ScreeningGenerator] 开始生成场次（未来 " + daysToGenerate + " 天，仅档期内影片）...");

        long existingCount = screeningMapper.selectCount(null);
        if (existingCount > 0) {
            // 被订单引用的场次保留，否则每次重启都会让历史订单断链
            List<Integer> keptIds = jdbcTemplate.queryForList(
                    "SELECT DISTINCT screening_id FROM orders WHERE screening_id IS NOT NULL", Integer.class);
            try {
                if (keptIds.isEmpty()) {
                    System.out.println("[ScreeningGenerator] 清空旧场次数据(" + existingCount + "条)...");
                    screeningMapper.delete(null);
                } else {
                    screeningMapper.delete(Wrappers.<Screening>lambdaQuery().notIn(Screening::getId, keptIds));
                    System.out.println("[ScreeningGenerator] 保留 " + keptIds.size() + " 条被订单引用的场次，其余重建");
                }
            } catch (Exception e) {
                System.out.println("[ScreeningGenerator] 清空失败(外键约束): " + e.getMessage() + ", 直接添加新数据");
            }
        }

        // 影厅占用表：保留场次也要占位，避免新排片压到已有场次上
        Map<String, List<LocalDateTime[]>> occupancy = loadOccupancy();

        int totalGenerated = 0;
        int activeDays = 0;
        for (int dayOffset = 0; dayOffset < daysToGenerate; dayOffset++) {
            LocalDate screeningDate = today.plusDays(dayOffset);
            List<Movie> active = activeMovies(movies, screeningDate);
            if (active.isEmpty()) {
                continue;
            }
            activeDays++;
            // 以日期为种子打乱，同一天重启结果一致，但每天片单不会完全一样
            Collections.shuffle(active, new Random(screeningDate.toEpochDay() * 31 + 7));

            int target = Math.min(MAX_SCREENINGS_PER_DAY,
                    Math.max(6, Math.min(active.size() * 2, MAX_SCREENINGS_PER_DAY)));
            int createdToday = 0;
            for (int round = 0; round < 2 && createdToday < target; round++) {
                for (Movie movie : active) {
                    if (createdToday >= target) {
                        break;
                    }
                    if (createOne(screeningDate, movie, occupancy)) {
                        createdToday++;
                    }
                }
            }
            totalGenerated += createdToday;
        }

        System.out.println("[ScreeningGenerator] 场次生成完成！覆盖 " + activeDays + " 天，共 "
                + totalGenerated + " 条场次");
    }

    private List<Movie> activeMovies(List<Movie> movies, LocalDate date) {
        List<Movie> active = new ArrayList<>();
        for (Movie movie : movies) {
            if (movie.getRunStart() == null || movie.getRunEnd() == null) {
                continue;
            }
            if (!date.isBefore(movie.getRunStart()) && !date.isAfter(movie.getRunEnd())) {
                active.add(movie);
            }
        }
        return active;
    }

    /**
     * 给一部影片在指定日期找一个空闲的「影厅 + 时段」，写入一条场次。
     *
     * @return 是否排片成功（当天所有影厅时段都满了则返回 false）
     */
    private boolean createOne(LocalDate date, Movie movie, Map<String, List<LocalDateTime[]>> occupancy) {
        int duration = movie.getDuration() != null ? movie.getDuration() : 120;
        int slotsPerDay = halls.length * timeSlots.length;
        // 用影片 id 和日期做偏移，让不同影片优先尝试不同时段，避免全挤在 19:00
        int offset = Math.floorMod(movie.getId() * 7 + date.getDayOfYear(), slotsPerDay);

        for (int k = 0; k < slotsPerDay; k++) {
            int idx = (offset + k) % slotsPerDay;
            int hallIdx = idx % halls.length;
            int slotIdx = idx / halls.length;

            LocalDateTime startTime = LocalDateTime.of(date, timeSlots[slotIdx]);
            // 已开场的时段不再排（当天重启时 9:30 可能已过）
            if (startTime.isBefore(LocalDateTime.now())) {
                continue;
            }
            LocalDateTime endTime = startTime.plusMinutes(duration + CLEANUP_MINUTES);
            String hall = halls[hallIdx];

            if (!isFree(occupancy, hall, startTime, endTime)) {
                continue;
            }

            BigDecimal price = movie.getPrice() != null ? movie.getPrice() : new BigDecimal("30.00");
            Screening screening = new Screening();
            screening.setMovieId(movie.getId());
            screening.setHallNumber(hall);
            screening.setStartTime(startTime);
            screening.setEndTime(endTime);
            screening.setPrice(price);
            screening.setShowDate(startTime);
            screening.setTotalSeats(seats[hallIdx]);
            screening.setRemainingSeats(seats[hallIdx]);
            screening.setStatus("AVAILABLE");
            screening.setVersion(1);
            screeningMapper.insert(screening);

            occupancy.computeIfAbsent(hall, key -> new ArrayList<>())
                    .add(new LocalDateTime[]{startTime, endTime});
            return true;
        }
        return false;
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

    /** 读取库里现存的（被订单保留的）场次，构建影厅占用表 */
    private Map<String, List<LocalDateTime[]>> loadOccupancy() {
        Map<String, List<LocalDateTime[]>> occupancy = new HashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT hall_number, start_time, end_time FROM screenings");
        for (Map<String, Object> row : rows) {
            LocalDateTime start = toDateTime(row.get("start_time"));
            if (start == null) {
                continue;
            }
            LocalDateTime end = toDateTime(row.get("end_time"));
            if (end == null) {
                end = start.plusMinutes(150);
            }
            occupancy.computeIfAbsent(String.valueOf(row.get("hall_number")), key -> new ArrayList<>())
                    .add(new LocalDateTime[]{start, end});
        }
        return occupancy;
    }

    /** JDBC 驱动可能返回 Timestamp 或 LocalDateTime，两种都要认，否则旧场次不会被占位 */
    private LocalDateTime toDateTime(Object value) {
        if (value instanceof java.sql.Timestamp ts) {
            return ts.toLocalDateTime();
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        return null;
    }

    private void migrateTable() {
        try {
            jdbcTemplate.execute("ALTER TABLE screenings MODIFY COLUMN show_time DATETIME NULL");
            System.out.println("[ScreeningGenerator] 已将 show_time 设为可为空");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] show_time 修改失败: " + e.getMessage());
        }

        try {
            jdbcTemplate.execute("ALTER TABLE screenings CHANGE COLUMN show_time start_time DATETIME NULL");
            System.out.println("[ScreeningGenerator] 已重命名 show_time -> start_time");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] 重命名跳过: " + e.getMessage());
        }

        try {
            jdbcTemplate.execute("ALTER TABLE screenings ADD COLUMN end_time DATETIME NULL");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] end_time 已存在或添加失败");
        }

        try {
            jdbcTemplate.execute("ALTER TABLE screenings ADD COLUMN price DECIMAL(10,2) NULL");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] price 已存在或添加失败");
        }

        try {
            jdbcTemplate.execute("ALTER TABLE screenings ADD COLUMN status VARCHAR(20) NULL DEFAULT 'AVAILABLE'");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] status 已存在或添加失败");
        }

        try {
            jdbcTemplate.execute("ALTER TABLE screenings ADD COLUMN show_date DATETIME NULL");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] show_date 已存在或添加失败");
        }

        // 影片档期：本影院的开画日与下线日
        try {
            jdbcTemplate.execute("ALTER TABLE movies ADD COLUMN run_start DATE NULL");
            System.out.println("[ScreeningGenerator] 已新增 movies.run_start");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] run_start 已存在或添加失败");
        }
        try {
            jdbcTemplate.execute("ALTER TABLE movies ADD COLUMN run_end DATE NULL");
            System.out.println("[ScreeningGenerator] 已新增 movies.run_end");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] run_end 已存在或添加失败");
        }
        try {
            jdbcTemplate.execute("CREATE INDEX idx_movie_run ON movies(run_start, run_end)");
            System.out.println("[ScreeningGenerator] 已创建 idx_movie_run 索引");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] idx_movie_run 已存在或创建跳过");
        }

        // 排片窗口拉长后场次数到千级，给「影片+开场时间」查询加个组合索引（幂等）
        try {
            jdbcTemplate.execute("CREATE INDEX idx_screening_movie_start ON screenings(movie_id, start_time)");
            System.out.println("[ScreeningGenerator] 已创建 idx_screening_movie_start 索引");
        } catch (Exception e) {
            System.out.println("[ScreeningGenerator] 索引已存在或创建跳过");
        }

        System.out.println("[ScreeningGenerator] 表结构迁移完成");
    }
}
