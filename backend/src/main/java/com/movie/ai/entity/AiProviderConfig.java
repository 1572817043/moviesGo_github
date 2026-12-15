package com.movie.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.movie.ai.crypto.AesTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
/** autoResultMap 为 true 时查询才会把 typeHandler 用在结果映射上，缺了它读出来就是密文 */
@TableName(value = "ai_provider_config", autoResultMap = true)
public class AiProviderConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Integer id;

    private String name;

    @TableField("base_url")
    private String baseUrl;

    /** 库里存 enc:v1: 前缀的 AES-256/GCM 密文，实体里始终是明文 */
    @TableField(value = "api_key", typeHandler = AesTypeHandler.class)
    private String apiKey;

    @TableField("chat_model")
    private String chatModel;

    @TableField("embed_model")
    private String embedModel;

    private BigDecimal temperature;

    @TableField("max_tokens")
    private Integer maxTokens;

    @TableField("timeout_ms")
    private Integer timeoutMs;

    private Integer enabled;

    @TableField("is_default")
    private Integer isDefault;

    /** 故障转移顺序：数值越小越优先，默认 100 */
    private Integer priority;

    /** 是否支持 function calling；购票助手/上片助手只选支持的厂商 */
    @TableField("supports_tools")
    private Integer supportsTools;

    private String remark;

    @TableField("create_time")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    @TableField("update_time")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
