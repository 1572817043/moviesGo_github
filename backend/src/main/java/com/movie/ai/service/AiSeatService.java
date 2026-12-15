package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.HallLayout;
import com.movie.entity.Order;
import com.movie.entity.Screening;
import com.movie.mapper.HallLayoutMapper;
import com.movie.mapper.OrderMapper;
import com.movie.mapper.ScreeningMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 座位视图：给 AI 提供"哪个区域还有座"的结构化数据，并按键位偏好挑座。
 * 已支付与待支付（锁座）的订单都计入占用，避免助手推荐到已被占的座位。
 */
@Service
@RequiredArgsConstructor
public class AiSeatService {

    private static final int DEFAULT_ROWS = 8;
    private static final int DEFAULT_COLS = 12;

    /** 评分参数：黄金排在 62% 处，排数偏差按 20% 影厅高度做高斯衰减 */
    private static final double IDEAL_ROW_RATIO = 0.62;
    private static final double ROW_BAND = 0.20;
    private static final double W_POSITION = 0.50;
    private static final double W_VIEW = 0.35;
    private static final double W_COMFORT = 0.15;
    /** 命中用户指定区域时的加分，只影响同分竞争 */
    private static final double ZONE_BONUS = 8.0;

    private final HallLayoutMapper hallLayoutMapper;
    private final OrderMapper orderMapper;
    private final ScreeningMapper screeningMapper;

    public record Layout(int rows, int cols) {
    }

    public Layout layout(String hallNumber) {
        HallLayout config = hallLayoutMapper.selectOne(Wrappers.<HallLayout>lambdaQuery()
                .eq(HallLayout::getHallNumber, hallNumber)
                .last("limit 1"));
        if (config != null && config.getRowsNum() != null && config.getColsNum() != null) {
            return new Layout(config.getRowsNum(), config.getColsNum());
        }
        return new Layout(DEFAULT_ROWS, DEFAULT_COLS);
    }

    /** 已占座位：paid=已售出，pending=待支付锁定 */
    public Set<String> occupied(Integer screeningId, boolean includePending) {
        List<String> statuses = includePending
                ? List.of("paid", "ticketed", "completed", "pending")
                : List.of("paid", "ticketed", "completed");
        List<Order> orders = orderMapper.selectList(Wrappers.<Order>lambdaQuery()
                .eq(Order::getScreeningId, screeningId)
                .in(Order::getStatus, statuses));
        Set<String> seats = new LinkedHashSet<>();
        for (Order order : orders) {
            String raw = order.getSeatNumber();
            if (raw == null || raw.isBlank()) {
                continue;
            }
            Arrays.stream(raw.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(seats::add);
        }
        return seats;
    }

    /** 可视化座位图：行列尺寸、每个座位的占用状态、按偏好推荐的座位 */
    /** 按场次编号直接出座位图，供 Controller 调用，避免 Controller 依赖 Mapper */
    public Map<String, Object> seatMapById(Integer screeningId, Integer count, String zone) {
        Screening screening = screeningMapper.selectById(screeningId);
        return screening == null ? null : seatMap(screening, count, zone);
    }

    public Map<String, Object> seatMap(Screening screening, Integer count, String zone) {
        Layout layout = layout(screening.getHallNumber());
        Set<String> paid = occupied(screening.getId(), false);
        Set<String> all = occupied(screening.getId(), true);
        Set<String> locked = new LinkedHashSet<>(all);
        locked.removeAll(paid);

        List<Map<String, Object>> seats = new ArrayList<>();
        for (int r = 1; r <= layout.rows(); r++) {
            for (int c = 1; c <= layout.cols(); c++) {
                String label = r + "排" + c + "座";
                Map<String, Object> seat = new LinkedHashMap<>();
                seat.put("row", r);
                seat.put("col", c);
                seat.put("label", label);
                seat.put("status", paid.contains(label) ? "sold" : locked.contains(label) ? "locked" : "free");
                seat.put("score", Math.round(score(r, c, layout, all) * 10) / 10.0);
                seats.add(seat);
            }
        }

        int wanted = count == null || count <= 0 ? 2 : Math.min(count, 6);
        List<String> recommended = pick(screening, wanted, zone);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("screeningId", screening.getId());
        result.put("hall", screening.getHallNumber());
        result.put("rows", layout.rows());
        result.put("cols", layout.cols());
        result.put("price", screening.getPrice());
        result.put("seats", seats);
        result.put("recommended", recommended);
        result.put("available", Math.max(layout.rows() * layout.cols() - all.size(), 0));
        return result;
    }

    /** 供 AI 工具调用：区域余座概况 */
    public Map<String, Object> status(Screening screening) {
        Layout layout = layout(screening.getHallNumber());
        Set<String> paid = occupied(screening.getId(), false);
        Set<String> all = occupied(screening.getId(), true);
        Set<String> pending = new LinkedHashSet<>(all);
        pending.removeAll(paid);

        int total = layout.rows() * layout.cols();
        List<Map<String, Object>> zones = new ArrayList<>();
        zones.add(zoneInfo("front", "前区", layout, 1, frontEnd(layout.rows()), all));
        zones.add(zoneInfo("middle", "中区", layout, frontEnd(layout.rows()) + 1, middleEnd(layout.rows()), all));
        zones.add(zoneInfo("back", "后区", layout, middleEnd(layout.rows()) + 1, layout.rows(), all));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("screeningId", screening.getId());
        result.put("hall", screening.getHallNumber());
        result.put("totalSeats", total);
        result.put("paid", paid.size());
        result.put("locked", pending.size());
        result.put("available", Math.max(total - all.size(), 0));
        result.put("zones", zones);
        return result;
    }

    private Map<String, Object> zoneInfo(String key, String label, Layout layout,
                                         int fromRow, int toRow, Set<String> occupied) {
        int available = 0;
        for (int r = fromRow; r <= toRow; r++) {
            for (int c = 1; c <= layout.cols(); c++) {
                if (!occupied.contains(r + "排" + c + "座")) {
                    available++;
                }
            }
        }
        Map<String, Object> zone = new LinkedHashMap<>();
        zone.put("zone", key);
        zone.put("label", label);
        zone.put("rows", fromRow == toRow ? (fromRow + "排") : (fromRow + "-" + toRow + "排"));
        zone.put("available", Math.max(available, 0));
        return zone;
    }

    /**
     * 座位综合评分（0~100），三个因子加权：
     * <ul>
     *   <li>位置 0.50：离"黄金排"越近越高。经验值取影厅 62% 处的排数，高斯衰减</li>
     *   <li>视角 0.35：离中轴线越远越低，按 1.7 次幂衰减（越靠边掉得越快）</li>
     *   <li>舒适 0.15：左右邻座被占的比例，邻座有人会降低舒适度</li>
     * </ul>
     */
    public double score(int row, int col, Layout layout, Set<String> occupied) {
        double idealRow = layout.rows() * IDEAL_ROW_RATIO;
        double sigma = Math.max(layout.rows() * ROW_BAND, 0.8);
        double position = Math.exp(-Math.pow(row - idealRow, 2) / (2 * sigma * sigma));

        double center = (layout.cols() + 1) / 2.0;
        double offset = Math.abs(col - center) / center;
        double view = Math.max(0, 1 - Math.pow(offset, 1.7));

        double comfort = comfort(row, col, layout, occupied);
        return 100 * (W_POSITION * position + W_VIEW * view + W_COMFORT * comfort);
    }

    /** 左右邻座空闲比例；靠墙位置只算存在的那一侧 */
    private double comfort(int row, int col, Layout layout, Set<String> occupied) {
        int checked = 0;
        int free = 0;
        for (int c : new int[]{col - 1, col + 1}) {
            if (c < 1 || c > layout.cols()) {
                continue;
            }
            checked++;
            if (!occupied.contains(row + "排" + c + "座")) {
                free++;
            }
        }
        return checked == 0 ? 1.0 : (double) free / checked;
    }

    /**
     * 按偏好挑座：对每种"同一排连续 count 个空位"的候选组合打分，取最高者。
     * 指定区域时同分优先落在该区域；区域整片售罄则自然退到相邻区域，不会返回空。
     */
    public List<String> pick(Screening screening, int count, String zone) {
        Layout layout = layout(screening.getHallNumber());
        Set<String> occupied = occupied(screening.getId(), true);
        String normalized = normalizeZone(zone);
        int[] zoneRows = zoneRange(layout, normalized);

        List<String> best = null;
        double bestScore = -1;

        for (int row = 1; row <= layout.rows(); row++) {
            int run = 0;
            for (int col = 1; col <= layout.cols() + 1; col++) {
                boolean free = col <= layout.cols() && !occupied.contains(row + "排" + col + "座");
                if (free) {
                    run++;
                    continue;
                }
                // 一段连续空位结束，若长度够就枚举其中的窗口
                for (int start = col - run; start + count - 1 < col; start++) {
                    double sum = 0;
                    List<String> group = new ArrayList<>(count);
                    for (int k = 0; k < count; k++) {
                        int c = start + k;
                        sum += score(row, c, layout, occupied);
                        group.add(row + "排" + c + "座");
                    }
                    double groupScore = sum / count;
                    if (zoneRows != null && row >= zoneRows[0] && row <= zoneRows[1]) {
                        groupScore += ZONE_BONUS;
                    }
                    if (groupScore > bestScore) {
                        bestScore = groupScore;
                        best = group;
                    }
                }
                run = 0;
            }
        }

        if (best != null) {
            return best;
        }
        // 没有连座时退化为按单座得分排序（仍优先满足区域偏好）
        List<Map<String, Object>> singles = new ArrayList<>();
        for (int row = 1; row <= layout.rows(); row++) {
            for (int col = 1; col <= layout.cols(); col++) {
                String label = row + "排" + col + "座";
                if (occupied.contains(label)) {
                    continue;
                }
                double value = score(row, col, layout, occupied);
                if (zoneRows != null && row >= zoneRows[0] && row <= zoneRows[1]) {
                    value += ZONE_BONUS;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("label", label);
                item.put("score", value);
                singles.add(item);
            }
        }
        singles.sort((a, b) -> Double.compare((double) b.get("score"), (double) a.get("score")));
        List<String> picked = new ArrayList<>();
        for (Map<String, Object> item : singles) {
            picked.add((String) item.get("label"));
            if (picked.size() == count) {
                break;
            }
        }
        return picked;
    }

    /** 区域对应的排区间；未指定偏好时返回 null */
    private int[] zoneRange(Layout layout, String zone) {
        if (zone == null) {
            return null;
        }
        return switch (zone) {
            case "front" -> new int[]{1, frontEnd(layout.rows())};
            case "back" -> new int[]{middleEnd(layout.rows()) + 1, layout.rows()};
            default -> new int[]{frontEnd(layout.rows()) + 1, middleEnd(layout.rows())};
        };
    }

    public String normalizeZone(String zone) {
        if (zone == null) {
            return null;
        }
        String value = zone.trim().toLowerCase();
        if (value.contains("前") || value.equals("front")) {
            return "front";
        }
        if (value.contains("后") || value.contains("末") || value.equals("back")) {
            return "back";
        }
        if (value.contains("中") || value.equals("middle") || value.equals("center")) {
            return "middle";
        }
        return null;
    }

    private int frontEnd(int rows) {
        return Math.max(1, rows / 3);
    }

    private int middleEnd(int rows) {
        return Math.max(frontEnd(rows) + 1, rows * 2 / 3);
    }

    /** 区间内先中间排、后两侧 */
    private List<Integer> centerFirstInRange(int from, int to) {
        List<Integer> order = new ArrayList<>();
        if (to < from) {
            return order;
        }
        int mid = (from + to) / 2;
        order.add(mid);
        for (int step = 1; step <= to - from; step++) {
            int down = mid - step;
            int up = mid + step;
            if (down >= from) {
                order.add(down);
            }
            if (up <= to) {
                order.add(up);
            }
        }
        return order;
    }

    private List<Integer> centerFirst(int total) {
        return centerFirstInRange(1, total);
    }
}
