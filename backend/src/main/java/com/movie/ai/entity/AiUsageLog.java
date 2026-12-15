package com.movie.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("ai_usage_log")
public class AiUsageLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Integer userId;

    private String scene;

    private String model;

    @TableField("prompt_tokens")
    private Integer promptTokens;

    @TableField("completion_tokens")
    private Integer completionTokens;

    @TableField("latency_ms")
    private Integer latencyMs;

    private Integer success;

    @TableField("error_msg")
    private String errorMsg;

    @TableField("provider_id")
    private Integer providerId;

    @TableField("provider_name")
    private String providerName;

    /** 1 表示本次请求由备用厂商完成 */
    private Integer fallback;

    @TableField("create_time")
    private LocalDateTime createTime;
}
