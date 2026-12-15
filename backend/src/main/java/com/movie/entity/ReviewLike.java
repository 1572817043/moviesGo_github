package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/** 评论点赞：同一用户对同一评论只能点一次 */
@Data
@TableName("review_like")
public class ReviewLike {

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("review_id")
    private Integer reviewId;

    @TableField("user_id")
    private Integer userId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("create_time")
    private LocalDateTime createTime;
}
