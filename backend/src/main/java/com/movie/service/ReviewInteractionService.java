package com.movie.service;

import com.movie.entity.Review;
import com.movie.entity.ReviewReply;

import java.util.List;
import java.util.Map;

/** 评论互动：点赞（可取消）与回复 */
public interface ReviewInteractionService {

    /** 给一页评论补上点赞数、当前用户是否已赞、回复列表 */
    void fill(List<Review> reviews, Integer userId);

    Map<String, Object> toggleLike(Integer reviewId, Integer userId);

    ReviewReply reply(Integer reviewId, Integer userId, String content);
}
