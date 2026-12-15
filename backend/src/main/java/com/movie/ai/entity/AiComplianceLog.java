package com.movie.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 内容安全命中日志：哪个方向、哪类、哪次会话 */
@Data
@TableName("ai_compliance_log")
public class AiComplianceLog {

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("user_id")
    private Integer userId;

    @TableField("session_id")
    private String sessionId;

    /** input / output */
    private String direction;

    private String category;

    /** 命中片段，已脱敏 */
    private String snippet;

    @TableField("create_time")
    private LocalDateTime createTime;
}
