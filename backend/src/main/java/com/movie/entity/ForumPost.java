package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("forum_post")
public class ForumPost {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Integer userId;

    /** 导入内容的作者昵称；为空时展示 users.name */
    private String authorName;

    private Integer movieId;

    private String title;

    private String content;

    /** JSON 数组，元素为 forum/xxx.jpg */
    private String images;

    private Integer likeCount;

    private Integer favoriteCount;

    private Integer commentCount;

    private Integer status;

    /** local / douban */
    private String source;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
