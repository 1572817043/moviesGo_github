package com.movie.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 多轮对话记录。role 取 user / assistant / tool，
 * 一轮问答落三行：用户提问、工具调用轨迹、模型回答。
 */
@Data
@TableName("ai_chat_message")
public class AiChatMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("session_id")
    private String sessionId;

    @TableField("user_id")
    private Integer userId;

    private String role;

    private String content;

    private Integer tokens;

    @TableField("create_time")
    private LocalDateTime createTime;
}
