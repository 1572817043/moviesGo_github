package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 观影记录：推荐系统的行为数据来源。
 * 一条记录 = 某用户看过某部电影（可带评分与收藏标记）。
 */
@Data
@TableName("watch_history")
public class WatchHistory {

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("user_id")
    private Integer userId;

    @TableField("movie_id")
    private Integer movieId;

    /** 1-5 星，可为空（只标记看过未评分） */
    private Integer rating;

    /** 是否收藏，1/0 */
    private Integer favorite;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("watched_at")
    private LocalDateTime watchedAt;

    /** online 线上购票 / offline 线下观影 */
    private String source;
}
