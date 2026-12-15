package com.movie.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 影迷圈只读查询：帖子列表/详情、两级评论。
 * 一条 JOIN SQL 取作者与影片，避免 N+1。
 */
@Service
@RequiredArgsConstructor
public class ForumQueryService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> list(int page, int size, Integer movieId, Integer authorId,
                                    Integer favoriteOf, Integer viewerId) {
        int current = Math.max(1, page);
        int pageSize = Math.max(1, Math.min(size, 30));
        StringBuilder where = new StringBuilder(" WHERE p.status = 1");
        List<Object> args = new ArrayList<>();
        if (movieId != null && movieId > 0) {
            where.append(" AND p.movie_id = ?");
            args.add(movieId);
        }
        if (authorId != null && authorId > 0) {
            where.append(" AND p.user_id = ?");
            args.add(authorId);
        }
        if (favoriteOf != null && favoriteOf > 0) {
            where.append(" AND EXISTS(SELECT 1 FROM forum_post_favorite f "
                    + "WHERE f.post_id = p.id AND f.user_id = ?)");
            args.add(favoriteOf);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM forum_post p" + where, Long.class, args.toArray());

        List<Object> queryArgs = new ArrayList<>();
        queryArgs.add(viewerId);
        queryArgs.addAll(args);
        queryArgs.add(pageSize);
        queryArgs.add((current - 1) * pageSize);
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT p.id, p.user_id, p.movie_id, p.title, p.content, p.images,
                       p.like_count, p.favorite_count, p.comment_count, p.create_time,
                       COALESCE(p.author_name, u.name) AS author_name, u.avatar_path AS author_avatar,
                       p.author_name IS NOT NULL AS imported,
                       m.title AS movie_title,
                       EXISTS(SELECT 1 FROM forum_post_like l
                              WHERE l.post_id = p.id AND l.user_id = ?) AS liked
                FROM forum_post p
                LEFT JOIN users u ON u.id = p.user_id
                LEFT JOIN movies m ON m.id = p.movie_id
                """ + where + " ORDER BY p.create_time DESC, p.id DESC LIMIT ? OFFSET ?",
                (rs, i) -> postRow(rs, true), queryArgs.toArray());

        markFavorited(rows, viewerId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", rows);
        out.put("total", total == null ? 0 : total);
        out.put("page", current);
        out.put("size", pageSize);
        out.put("hasMore", (long) current * pageSize < (total == null ? 0 : total));
        return out;
    }

    public Map<String, Object> detail(long id, Integer viewerId) {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT p.id, p.user_id, p.movie_id, p.title, p.content, p.images,
                       p.like_count, p.favorite_count, p.comment_count, p.create_time,
                       COALESCE(p.author_name, u.name) AS author_name, u.avatar_path AS author_avatar,
                       p.author_name IS NOT NULL AS imported,
                       m.title AS movie_title,
                       EXISTS(SELECT 1 FROM forum_post_like l
                              WHERE l.post_id = p.id AND l.user_id = ?) AS liked
                FROM forum_post p
                LEFT JOIN users u ON u.id = p.user_id
                LEFT JOIN movies m ON m.id = p.movie_id
                WHERE p.id = ? AND p.status = 1
                """, (rs, i) -> postRow(rs, false), viewerId, id);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("帖子不存在或已删除");
        }
        markFavorited(rows, viewerId);
        return rows.get(0);
    }

    /** 主评论分页；子回复一次性取回并按根评论分组 */
    public Map<String, Object> comments(long postId, int page, int size, Integer viewerId) {
        int current = Math.max(1, page);
        int pageSize = Math.max(1, Math.min(size, 20));
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_comment WHERE post_id = ? AND parent_id IS NULL AND status = 1",
                Long.class, postId);
        List<Map<String, Object>> roots = jdbc.query("""
                SELECT c.id, c.user_id, c.parent_id, c.reply_to_user_id, c.content,
                       c.like_count, c.create_time,
                       COALESCE(c.author_name, u.name) AS author_name, u.avatar_path AS author_avatar,
                       c.author_name IS NOT NULL AS imported,
                       EXISTS(SELECT 1 FROM forum_comment_like l
                              WHERE l.comment_id = c.id AND l.user_id = ?) AS liked
                FROM forum_comment c
                LEFT JOIN users u ON u.id = c.user_id
                WHERE c.post_id = ? AND c.parent_id IS NULL AND c.status = 1
                ORDER BY c.create_time ASC, c.id ASC
                LIMIT ? OFFSET ?
                """, (rs, i) -> commentRow(rs), viewerId, postId, pageSize, (current - 1) * pageSize);

        if (!roots.isEmpty()) {
            List<Long> ids = roots.stream().map(r -> ((Number) r.get("id")).longValue()).toList();
            String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
            List<Object> args = new ArrayList<>();
            args.add(viewerId);
            args.addAll(ids);
            String replySql = "SELECT c.id, c.user_id, c.parent_id, c.reply_to_user_id, c.content, "
                    + "c.like_count, c.create_time, COALESCE(c.author_name, u.name) AS author_name, "
                    + "u.avatar_path AS author_avatar, c.author_name IS NOT NULL AS imported, "
                    + "ru.name AS reply_to_name, "
                    + "EXISTS(SELECT 1 FROM forum_comment_like l WHERE l.comment_id = c.id AND l.user_id = ?) AS liked "
                    + "FROM forum_comment c LEFT JOIN users u ON u.id = c.user_id "
                    + "LEFT JOIN users ru ON ru.id = c.reply_to_user_id "
                    + "WHERE c.parent_id IN (" + marks + ") AND c.status = 1 ORDER BY c.id ASC";
            List<Map<String, Object>> replies = jdbc.query(replySql, (rs, i) -> {
                Map<String, Object> row = commentRow(rs);
                row.put("replyToName", rs.getString("reply_to_name"));
                return row;
            }, args.toArray());

            Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
            for (Map<String, Object> reply : replies) {
                Long rootId = ((Number) reply.get("parentId")).longValue();
                grouped.computeIfAbsent(rootId, k -> new ArrayList<>()).add(reply);
            }
            for (Map<String, Object> root : roots) {
                Long rootId = ((Number) root.get("id")).longValue();
                root.put("replies", grouped.getOrDefault(rootId, List.of()));
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", roots);
        out.put("total", total == null ? 0 : total);
        out.put("page", current);
        out.put("size", pageSize);
        out.put("hasMore", (long) current * pageSize < (total == null ? 0 : total));
        return out;
    }

    /** 公开主页：昵称、加入时间、发帖/评论/获赞数，以及帖子分页 */
    public Map<String, Object> userProfile(int userId, int page, int size, Integer viewerId) {
        List<Map<String, Object>> users = jdbc.query(
                "SELECT id, name, create_time FROM users WHERE id = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getInt("id"));
                    row.put("name", rs.getString("name"));
                    row.put("initial", rs.getString("name") == null ? "影"
                            : rs.getString("name").substring(0, 1).toUpperCase());
                    LocalDateTime joined = rs.getObject("create_time", LocalDateTime.class);
                    row.put("joinedAt", joined == null ? "" : joined.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM")));
                    return row;
                }, userId);
        if (users.isEmpty()) {
            throw new IllegalArgumentException("用户不存在");
        }
        Long posts = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_post WHERE user_id = ? AND status = 1", Long.class, userId);
        Long comments = jdbc.queryForObject(
                "SELECT COUNT(*) FROM forum_comment WHERE user_id = ? AND status = 1", Long.class, userId);
        Long likes = jdbc.queryForObject(
                "SELECT COALESCE(SUM(like_count), 0) FROM forum_post WHERE user_id = ? AND status = 1", Long.class, userId);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("posts", posts == null ? 0 : posts);
        stats.put("comments", comments == null ? 0 : comments);
        stats.put("likes", likes == null ? 0 : likes);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", users.get(0));
        out.put("stats", stats);
        out.put("posts", list(page, size, null, userId, null, viewerId));
        return out;
    }

    /** 单条评论转前端结构，评论写入成功后复用 */
    public Map<String, Object> commentView(Map<String, Object> source) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", ((Number) source.get("id")).longValue());
        row.put("content", source.get("content"));
        row.put("likeCount", ((Number) source.get("like_count")).intValue());
        row.put("createTime", formatTime((LocalDateTime) source.get("create_time")));
        row.put("author", author(((Number) source.get("user_id")).intValue(),
                (String) source.get("author_name"), (String) source.get("author_avatar"), false));
        Object parent = source.get("parent_id");
        row.put("parentId", parent == null ? null : ((Number) parent).longValue());
        return row;
    }

    public String formatTime(LocalDateTime time) {
        return time == null ? "" : time.format(TIME);
    }

    public String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Map<String, Object> postRow(java.sql.ResultSet rs, boolean excerptOnly) throws java.sql.SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getLong("id"));
        row.put("title", rs.getString("title"));
        String content = rs.getString("content");
        row.put("content", excerptOnly ? null : content);
        row.put("excerpt", excerptOnly ? excerpt(content) : null);
        row.put("images", readImages(rs.getString("images")));
        row.put("likeCount", rs.getInt("like_count"));
        row.put("favoriteCount", rs.getInt("favorite_count"));
        row.put("commentCount", rs.getInt("comment_count"));
        row.put("liked", rs.getBoolean("liked"));
        row.put("createTime", formatTime(rs.getObject("create_time", LocalDateTime.class)));
        row.put("author", author(rs.getInt("user_id"), rs.getString("author_name"),
                rs.getString("author_avatar"), rs.getBoolean("imported")));
        long movieId = rs.getLong("movie_id");
        if (!rs.wasNull()) {
            Map<String, Object> movie = new LinkedHashMap<>();
            movie.put("id", movieId);
            movie.put("title", rs.getString("movie_title"));
            row.put("movie", movie);
        }
        return row;
    }

    private Map<String, Object> commentRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getLong("id"));
        row.put("content", rs.getString("content"));
        row.put("likeCount", rs.getInt("like_count"));
        row.put("liked", rs.getBoolean("liked"));
        row.put("createTime", formatTime(rs.getObject("create_time", LocalDateTime.class)));
        row.put("author", author(rs.getInt("user_id"), rs.getString("author_name"),
                rs.getString("author_avatar"), rs.getBoolean("imported")));
        long parentId = rs.getLong("parent_id");
        row.put("parentId", rs.wasNull() ? null : parentId);
        return row;
    }

    private Map<String, Object> author(int id, String name, String avatar, boolean imported) {
        Map<String, Object> author = new LinkedHashMap<>();
        author.put("id", id);
        author.put("name", name == null || name.isBlank() ? "影迷" : name);
        author.put("avatar", avatar);
        author.put("imported", imported);
        author.put("initial", name == null || name.isBlank() ? "影" : name.substring(0, 1).toUpperCase());
        return author;
    }

    /** 给一页帖子补当前用户的收藏状态，避免主查询参数过多 */
    private void markFavorited(List<Map<String, Object>> rows, Integer viewerId) {
        if (viewerId == null || rows.isEmpty()) {
            return;
        }
        List<Long> ids = rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(viewerId);
        args.addAll(ids);
        List<Long> favorites = jdbc.queryForList(
                "SELECT post_id FROM forum_post_favorite WHERE user_id = ? AND post_id IN (" + marks + ")",
                Long.class, args.toArray());
        Set<Long> set = new HashSet<>(favorites);
        for (Map<String, Object> row : rows) {
            row.put("favorited", set.contains(((Number) row.get("id")).longValue()));
        }
    }

    private String excerpt(String content) {
        if (content == null) {
            return "";
        }
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() > 120 ? flat.substring(0, 120) + "…" : flat;
    }

    private List<String> readImages(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
