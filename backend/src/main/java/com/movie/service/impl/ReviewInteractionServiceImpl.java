package com.movie.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.entity.Review;
import com.movie.entity.ReviewLike;
import com.movie.entity.ReviewReply;
import com.movie.entity.User;
import com.movie.mapper.ReviewLikeMapper;
import com.movie.mapper.ReviewReplyMapper;
import com.movie.mapper.UserMapper;
import com.movie.service.ReviewInteractionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewInteractionServiceImpl implements ReviewInteractionService {

    private final ReviewLikeMapper likeMapper;
    private final ReviewReplyMapper replyMapper;
    private final UserMapper userMapper;

    @Override
    public void fill(List<Review> reviews, Integer userId) {
        if (reviews == null || reviews.isEmpty()) {
            return;
        }
        List<Integer> ids = reviews.stream().map(Review::getId).toList();

        List<ReviewLike> likes = likeMapper.selectList(Wrappers.<ReviewLike>lambdaQuery()
                .in(ReviewLike::getReviewId, ids));
        Map<Integer, Long> counts = likes.stream()
                .collect(Collectors.groupingBy(ReviewLike::getReviewId, Collectors.counting()));
        Map<Integer, Boolean> liked = new LinkedHashMap<>();
        for (ReviewLike like : likes) {
            if (userId != null && userId.equals(like.getUserId())) {
                liked.put(like.getReviewId(), true);
            }
        }

        List<ReviewReply> replies = replyMapper.selectList(Wrappers.<ReviewReply>lambdaQuery()
                .in(ReviewReply::getReviewId, ids)
                .orderByAsc(ReviewReply::getCreateTime));
        Map<Integer, String> names = new LinkedHashMap<>();
        if (!replies.isEmpty()) {
            List<Integer> userIds = replies.stream().map(ReviewReply::getUserId).distinct().toList();
            names = userMapper.selectBatchIds(userIds).stream()
                    .collect(Collectors.toMap(User::getId, User::getName, (a, b) -> a));
        }
        Map<Integer, String> nameMap = names;
        Map<Integer, List<ReviewReply>> replyMap = replies.stream()
                .peek(r -> r.setUserName(nameMap.getOrDefault(r.getUserId(), "用户" + r.getUserId())))
                .collect(Collectors.groupingBy(ReviewReply::getReviewId,
                        Collectors.mapping(Function.identity(), Collectors.toList())));

        for (Review review : reviews) {
            review.setLikeCount(counts.getOrDefault(review.getId(), 0L));
            review.setLiked(liked.getOrDefault(review.getId(), false));
            review.setReplies(replyMap.getOrDefault(review.getId(), new ArrayList<>()));
        }
    }

    @Override
    @Transactional
    public Map<String, Object> toggleLike(Integer reviewId, Integer userId) {
        ReviewLike exists = likeMapper.selectOne(Wrappers.<ReviewLike>lambdaQuery()
                .eq(ReviewLike::getReviewId, reviewId)
                .eq(ReviewLike::getUserId, userId)
                .last("limit 1"));
        boolean liked;
        if (exists == null) {
            ReviewLike like = new ReviewLike();
            like.setReviewId(reviewId);
            like.setUserId(userId);
            like.setCreateTime(LocalDateTime.now());
            likeMapper.insert(like);
            liked = true;
        } else {
            likeMapper.deleteById(exists.getId());
            liked = false;
        }
        Long count = likeMapper.selectCount(Wrappers.<ReviewLike>lambdaQuery()
                .eq(ReviewLike::getReviewId, reviewId));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("liked", liked);
        data.put("likeCount", count == null ? 0 : count);
        return data;
    }

    @Override
    @Transactional
    public ReviewReply reply(Integer reviewId, Integer userId, String content) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (text.length() > 300) {
            throw new IllegalArgumentException("回复最多 300 字");
        }
        ReviewReply reply = new ReviewReply();
        reply.setReviewId(reviewId);
        reply.setUserId(userId);
        reply.setContent(text);
        reply.setCreateTime(LocalDateTime.now());
        replyMapper.insert(reply);
        User user = userMapper.selectById(userId);
        reply.setUserName(user == null ? "我" : user.getName());
        return reply;
    }
}
