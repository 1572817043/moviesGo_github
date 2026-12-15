package com.movie.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("user_id")
    private Integer userId;

    @TableField("movie_id")
    private Integer movieId;

    @TableField("screening_id")
    private Integer screeningId;

    @TableField("seat_number")
    private String seatNumber;

    @TableField("total_price")
    private BigDecimal totalPrice;

    private String status;

    private Integer version;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("cancel_time")
    private LocalDateTime cancelTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("pay_time")
    private LocalDateTime payTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("ticket_time")
    private LocalDateTime ticketTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("complete_time")
    private LocalDateTime completeTime;

    /** 取票码：支付出票后生成，影院自助机输入 */
    @TableField("ticket_code")
    private String ticketCode;

    @TableField("refund_fee")
    private BigDecimal refundFee;

    @TableField("refund_amount")
    private BigDecimal refundAmount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("refund_time")
    private LocalDateTime refundTime;

    @TableField("coupon_id")
    private Integer couponId;

    @TableField("discount_amount")
    private BigDecimal discountAmount;

    @TableField("change_count")
    private Integer changeCount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("change_time")
    private LocalDateTime changeTime;

    @TableField("original_screening_id")
    private Integer originalScreeningId;

    @TableField("change_due")
    private BigDecimal changeDue;

    @TableField("change_refund")
    private BigDecimal changeRefund;

    /** 儿童票张数（仅亲子场，票价五折） */
    @TableField("child_count")
    private Integer childCount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField(exist = false)
    private String movieTitle;

    @TableField(exist = false)
    private String hallNumber;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField(exist = false)
    private LocalDateTime showTime;

    @TableField(exist = false)
    private String userName;
}
