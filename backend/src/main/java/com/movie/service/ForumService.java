package com.movie.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.movie.entity.ForumComment;
import com.movie.entity.ForumCommentLike;
import com.movie.entity.ForumPost;
import com.movie.entity.ForumPostLike;
import com.movie.mapper.ForumCommentLikeMapper;
import com.movie.mapper.ForumCommentMapper;
import com.movie.mapper.ForumPostLikeMapper;
import com.movie.mapper.ForumPostMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 影迷圈写操作：发帖、删帖、点赞、两级评论 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForumService {

    private static final int MAX_TITLE = 60;
    private static final int MAX_CONTENT = 2000;
    private static final int MAX_COMMENT = 500;
    private static final int MAX_IMAGES = 9;

    private final ForumPostMapper postMapper;
    private final ForumCommentMapper commentMapper;
    private final ForumPostLikeMapper postLikeMapper;
    private final ForumCommentLikeMapper commentLikeMapper;
    private final ForumQueryService queryService;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public Map<String, Object> create(Integer userId, Map<String, Object> body) {
        String title = queryService.text(body.get("title"));
        String content = queryService.text(body.get("content"));
        if (title.length() < 2 || title.length() > MAX_TITLE) {
            throw new IllegalArgumentException("标题需在 2–" + MAX_TITLE + " 个字之间");
        }
        if (content.isBlank()) {
            throw new IllegalArgumentException("正文不能为空");
        }
        if (content.length() > MAX_CONTENT) {
            throw new IllegalArgumentException("正文最多 " + MAX_CONTENT + " 个字");
        }
        ForumPost post = new ForumPost();
        post.setUserId(userId);
        post.setMovieId(intOrNull(body.get("movieId")));
        post.setTitle(title);
        post.setContent(content);
        post.setImages(writeImages(images(body.get("images"))));
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setStatus(1);
        post.setCreateTime(LocalDateTime.now());
        post.setUpdateTime(post.getCreateTime());
        postMapper.insert(post);
        return queryService.detail(post.getId(), userId);
    }

    @Transactional
    public void deletePost(long id, Integer userId, boolean admin) {
        ForumPost post = postMapper.selectById(id);
        if (post == null || post.getStatus() == null || post.getStatus() != 1) {
            throw new IllegalArgumentException("帖子不存在或已删除");
        }
        if (!admin && !userId.equals(post.getUserId())) {
            throw new IllegalArgumentException("只能删除自己的帖子");
        }
        jdbc.update("DELETE FROM forum_comment_like WHERE comment_id IN (SELECT id FROM forum_comment WHERE post_id = ?)", id);
        jdbc.update("DELETE FROM forum_comment WHERE post_id = ?", id);
        jdbc.update("DELETE FROM forum_post_like WHERE post_id = ?", id);
        postMapper.deleteById(id);
    }

    /** 点赞 / 取消点赞，返回最新状态 */
    @Transactional
    public Map<String, Object> togglePostLike(long postId, Integer userId) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getStatus() == null || post.getStatus() != 1) {
            throw new IllegalArgumentException("帖子不存在或已删除");
        }
        Long exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_post_like WHERE post_id = ? AND user_id = ?",
                Long.class, postId, userId);
        boolean liked;
        if (exists != null && exists > 0) {
            jdbc.update("DELETE FROM forum_post_like WHERE post_id = ? AND user_id = ?", postId, userId);
            jdbc.update("UPDATE forum_post SET like_count = GREATEST(like_count - 1, 0) WHERE id = ?", postId);
            liked = false;
        } else {
            ForumPostLike like = new ForumPostLike();
            like.setPostId(postId);
            like.setUserId(userId);
            like.setCreateTime(LocalDateTime.now());
            postLikeMapper.insert(like);
            jdbc.update("UPDATE forum_post SET like_count = like_count + 1 WHERE id = ?", postId);
            liked = true;
        }
        Integer count = jdbc.queryForObject("SELECT like_count FROM forum_post WHERE id = ?", Integer.class, postId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("liked", liked);
        out.put("likeCount", count == null ? 0 : count);
        return out;
    }

    /** 收藏 / 取消收藏 */
    @Transactional
    public Map<String, Object> toggleFavorite(long postId, Integer userId) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getStatus() == null || post.getStatus() != 1) {
            throw new IllegalArgumentException("帖子不存在或已删除");
        }
        Long exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_post_favorite WHERE post_id = ? AND user_id = ?",
                Long.class, postId, userId);
        boolean favorited;
        if (exists != null && exists > 0) {
            jdbc.update("DELETE FROM forum_post_favorite WHERE post_id = ? AND user_id = ?", postId, userId);
            jdbc.update("UPDATE forum_post SET favorite_count = GREATEST(favorite_count - 1, 0) WHERE id = ?", postId);
            favorited = false;
        } else {
            jdbc.update("INSERT INTO forum_post_favorite (post_id, user_id, create_time) VALUES (?, ?, NOW())",
                    postId, userId);
            jdbc.update("UPDATE forum_post SET favorite_count = favorite_count + 1 WHERE id = ?", postId);
            favorited = true;
        }
        Integer count = jdbc.queryForObject(
                "SELECT favorite_count FROM forum_post WHERE id = ?", Integer.class, postId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("favorited", favorited);
        out.put("favoriteCount", count == null ? 0 : count);
        return out;
    }

    /** 发表评论：带 parentId 时挂到该评论所在的根评论下，并记录“回复谁” */
    @Transactional
    public Map<String, Object> addComment(long postId, Integer userId, Map<String, Object> body) {
        String content = queryService.text(body.get("content"));
        if (content.isBlank()) {
            throw new IllegalArgumentException("评论不能为空");
        }
        if (content.length() > MAX_COMMENT) {
            throw new IllegalArgumentException("评论最多 " + MAX_COMMENT + " 个字");
        }
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getStatus() == null || post.getStatus() != 1) {
            throw new IllegalArgumentException("帖子不存在或已删除");
        }

        Long parentId = longOrNull(body.get("parentId"));
        Long rootId = null;
        Integer replyToUserId = null;
        Long replyToCommentId = null;
        if (parentId != null) {
            ForumComment target = commentMapper.selectById(parentId);
            if (!available(target) || target.getPostId() == null || target.getPostId() != postId) {
                throw new IllegalArgumentException("回复的评论不存在");
            }
            if (target.getParentId() == null) {
                // 直接回复主评论：挂在主评论下，不显示“回复 @”
                rootId = target.getId();
            } else {
                rootId = target.getParentId();
                replyToUserId = target.getUserId();
                replyToCommentId = target.getId();
            }

            Long explicitTarget = longOrNull(body.get("replyToCommentId"));
            if (explicitTarget != null && !explicitTarget.equals(target.getId())) {
                ForumComment quoted = commentMapper.selectById(explicitTarget);
                if (available(quoted) && quoted.getPostId() != null && quoted.getPostId() == postId) {
                    rootId = quoted.getParentId() == null ? quoted.getId() : quoted.getParentId();
                    replyToUserId = quoted.getUserId();
                    replyToCommentId = quoted.getId();
                }
            }
        }

        ForumComment comment = new ForumComment();
        comment.setPostId(postId);
        comment.setUserId(userId);
        comment.setParentId(rootId);
        comment.setReplyToUserId(replyToUserId);
        comment.setReplyToCommentId(replyToCommentId);
        comment.setContent(content);
        comment.setLikeCount(0);
        comment.setStatus(1);
        comment.setCreateTime(LocalDateTime.now());
        commentMapper.insert(comment);
        jdbc.update("UPDATE forum_post SET comment_count = comment_count + 1 WHERE id = ?", postId);

        Map<String, Object> out = queryService.commentView(jdbc.queryForMap("""
                SELECT c.id, c.user_id, c.parent_id, c.content, c.like_count, c.create_time,
                       u.name AS author_name, u.avatar_path AS author_avatar
                FROM forum_comment c LEFT JOIN users u ON u.id = c.user_id
                WHERE c.id = ?
                """, comment.getId()));
        out.put("liked", false);
        out.put("replies", List.of());
        if (replyToUserId != null) {
            try {
                out.put("replyToName", jdbc.queryForObject(
                        "SELECT name FROM users WHERE id = ?", String.class, replyToUserId));
            } catch (Exception ignored) {
                // 被回复用户已注销时忽略昵称
            }
        }
        return out;
    }

    @Transactional
    public void deleteComment(long id, Integer userId, boolean admin) {
        ForumComment comment = commentMapper.selectById(id);
        if (!available(comment)) {
            throw new IllegalArgumentException("评论不存在或已删除");
        }
        if (!admin && !userId.equals(comment.getUserId())) {
            throw new IllegalArgumentException("只能删除自己的评论");
        }
        int removed;
        if (comment.getParentId() == null) {
            List<Long> replyIds = jdbc.queryForList(
                    "SELECT id FROM forum_comment WHERE parent_id = ?", Long.class, id);
            if (!replyIds.isEmpty()) {
                String marks = String.join(",", java.util.Collections.nCopies(replyIds.size(), "?"));
                jdbc.update("DELETE FROM forum_comment_like WHERE comment_id IN (" + marks + ")", replyIds.toArray());
                jdbc.update("DELETE FROM forum_comment WHERE parent_id = ?", id);
            }
            removed = 1 + replyIds.size();
        } else {
            removed = 1;
        }
        jdbc.update("DELETE FROM forum_comment_like WHERE comment_id = ?", id);
        commentMapper.deleteById(id);
        jdbc.update("UPDATE forum_post SET comment_count = GREATEST(comment_count - ?, 0) WHERE id = ?",
                removed, comment.getPostId());
    }

    @Transactional
    public Map<String, Object> toggleCommentLike(long id, Integer userId) {
        ForumComment comment = commentMapper.selectById(id);
        if (!available(comment)) {
            throw new IllegalArgumentException("评论不存在或已删除");
        }
        Long exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_comment_like WHERE comment_id = ? AND user_id = ?",
                Long.class, id, userId);
        boolean liked;
        if (exists != null && exists > 0) {
            jdbc.update("DELETE FROM forum_comment_like WHERE comment_id = ? AND user_id = ?", id, userId);
            jdbc.update("UPDATE forum_comment SET like_count = GREATEST(like_count - 1, 0) WHERE id = ?", id);
            liked = false;
        } else {
            ForumCommentLike like = new ForumCommentLike();
            like.setCommentId(id);
            like.setUserId(userId);
            like.setCreateTime(LocalDateTime.now());
            commentLikeMapper.insert(like);
            jdbc.update("UPDATE forum_comment SET like_count = like_count + 1 WHERE id = ?", id);
            liked = true;
        }
        Integer count = jdbc.queryForObject("SELECT like_count FROM forum_comment WHERE id = ?", Integer.class, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("liked", liked);
        out.put("likeCount", count == null ? 0 : count);
        return out;
    }

    private boolean available(ForumComment comment) {
        return comment != null && comment.getStatus() != null && comment.getStatus() == 1;
    }

    private List<String> images(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> keys = new ArrayList<>();
        for (Object item : list) {
            String key = queryService.text(item);
            if (key.startsWith("forum/") && key.length() < 200) {
                keys.add(key);
            }
            if (keys.size() >= MAX_IMAGES) {
                break;
            }
        }
        return keys;
    }

    private String writeImages(List<String> keys) {
        try {
            return objectMapper.writeValueAsString(keys);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Integer intOrNull(Object value) {
        try {
            int parsed = Integer.parseInt(queryService.text(value));
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long longOrNull(Object value) {
        try {
            long parsed = Long.parseLong(queryService.text(value));
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
