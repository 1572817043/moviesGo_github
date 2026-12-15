package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 发票申请：一张订单最多一张，管理员开具后状态变为 issued */
@Data
@TableName("invoice")
public class Invoice {

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("order_id")
    private Integer orderId;

    @TableField("user_id")
    private Integer userId;

    @TableField("title_type")
    private String titleType;

    private String title;

    @TableField("tax_no")
    private String taxNo;

    private String email;

    private BigDecimal amount;

    private String status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("create_time")
    private LocalDateTime createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("issued_at")
    private LocalDateTime issuedAt;

    @TableField(exist = false)
    private String movieTitle;

    @TableField(exist = false)
    private String userName;
}
