package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("forum_comment")
public class ForumComment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long postId;

    private Integer userId;

    /** 导入内容的作者昵称；为空时展示 users.name */
    private String authorName;

    /** 根评论 id；为空表示主评论 */
    private Long parentId;

    private Integer replyToUserId;

    private Long replyToCommentId;

    private String content;

    private Integer likeCount;

    private Integer status;

    private LocalDateTime createTime;
}
