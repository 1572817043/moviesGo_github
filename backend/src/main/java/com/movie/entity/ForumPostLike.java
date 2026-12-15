package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("forum_post_like")
public class ForumPostLike {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long postId;

    private Integer userId;

    private LocalDateTime createTime;
}
