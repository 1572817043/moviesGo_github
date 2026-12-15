package com.movie.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.HallLayout;
import com.movie.mapper.HallLayoutMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 座位号合法性校验：格式、行列范围、重复提交。
 * 防止绕过前端直接提交 “99排99座” 之类的非法座位。
 */
@Component
@RequiredArgsConstructor
public class SeatValidator {

    private static final Pattern SEAT = Pattern.compile("^(\\d+)排(\\d+)座$");
    private static final int DEFAULT_ROWS = 8;
    private static final int DEFAULT_COLS = 12;

    private final HallLayoutMapper hallLayoutMapper;

    public void validate(String hallNumber, List<String> seats) {
        if (seats == null || seats.isEmpty()) {
            throw new IllegalArgumentException("请选择座位");
        }
        HallLayout layout = hallLayoutMapper.selectOne(Wrappers.<HallLayout>lambdaQuery()
                .eq(HallLayout::getHallNumber, hallNumber)
                .last("limit 1"));
        int rows = layout != null && layout.getRowsNum() != null ? layout.getRowsNum() : DEFAULT_ROWS;
        int cols = layout != null && layout.getColsNum() != null ? layout.getColsNum() : DEFAULT_COLS;

        Set<String> seen = new HashSet<>();
        for (String raw : seats) {
            String seat = raw == null ? "" : raw.trim();
            Matcher m = SEAT.matcher(seat);
            if (!m.matches()) {
                throw new IllegalArgumentException("座位格式不正确：" + seat);
            }
            int row = Integer.parseInt(m.group(1));
            int col = Integer.parseInt(m.group(2));
            if (row < 1 || row > rows || col < 1 || col > cols) {
                throw new IllegalArgumentException(hallNumber + " 没有 " + seat + " 这个座位");
            }
            if (!seen.add(seat)) {
                throw new IllegalArgumentException("座位重复：" + seat);
            }
        }
    }
}
