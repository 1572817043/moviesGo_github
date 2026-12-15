package com.movie.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class RecommendItem {
    private Integer movieId;
    private String title;
    private String genre;
    private String posterPath;
    private BigDecimal price;
    private String releaseDate;
    /** 匹配度 0-100 */
    private Double score;
    /** 推荐理由文案 */
    private String reason;
    /** 分项得分，便于答辩展示算法构成 */
    private Double cfScore;
    /** 用户协同过滤分 */
    private Double ucfScore;
    private Double contentScore;
    private Double popScore;
    /** 新鲜度（开画越近越高） */
    private Double freshScore;
    /** hybrid / cold / popular */
    private String strategy;
    /** 档期状态：SHOWING/ENDING/UPCOMING/OFFLINE */
    private String runStatus;
}
