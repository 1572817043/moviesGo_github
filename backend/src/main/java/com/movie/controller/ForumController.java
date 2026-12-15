package com.movie.controller;

import com.movie.common.Result;
import com.movie.entity.User;
import com.movie.service.CosStorageService;
import com.movie.service.ForumQueryService;
import com.movie.service.ForumService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** 影迷圈：帖子、图片上传（COS）、点赞与两级评论 */
@Slf4j
@RestController
@RequestMapping("/api/forum")
@RequiredArgsConstructor
public class ForumController {

    private static final long MAX_IMAGE_BYTES = 5 * 1024 * 1024L;

    private final ForumService forumService;
    private final ForumQueryService queryService;
    private final CosStorageService cosStorage;

    @Value("${file.upload-dir}")
    private String uploadDir;

    @GetMapping("/posts")
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int size,
                                            @RequestParam(required = false) Integer movieId,
                                            HttpSession session) {
        Integer viewerId = userId(session);
        return Result.success(queryService.list(page, size, movieId, null, null, viewerId));
    }

    /** 我收藏的帖子 */
    @GetMapping("/favorites")
    public Result<Map<String, Object>> favorites(@RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size,
                                                 HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(queryService.list(page, size, null, null, user.getId(), user.getId()));
    }

    /** 公开主页：只暴露论坛昵称、加入时间与发帖/评论统计 */
    @GetMapping("/users/{id}")
    public Result<Map<String, Object>> userProfile(@PathVariable int id,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size,
                                                   HttpSession session) {
        return Result.success(queryService.userProfile(id, page, size, userId(session)));
    }

    @GetMapping("/posts/{id}")
    public Result<Map<String, Object>> detail(@PathVariable long id, HttpSession session) {
        return Result.success(queryService.detail(id, userId(session)));
    }

    @PostMapping("/posts")
    public Result<Map<String, Object>> create(@RequestBody Map<String, Object> body, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(forumService.create(user.getId(), body));
    }

    @DeleteMapping("/posts/{id}")
    public Result<Void> deletePost(@PathVariable long id, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        forumService.deletePost(id, user.getId(), "admin".equals(user.getRole()));
        return Result.success("已删除", null);
    }

    @PostMapping("/posts/{id}/favorite")
    public Result<Map<String, Object>> favoritePost(@PathVariable long id, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(forumService.toggleFavorite(id, user.getId()));
    }

    @PostMapping("/posts/{id}/like")
    public Result<Map<String, Object>> likePost(@PathVariable long id, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(forumService.togglePostLike(id, user.getId()));
    }

    @GetMapping("/posts/{id}/comments")
    public Result<Map<String, Object>> comments(@PathVariable long id,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "10") int size,
                                                HttpSession session) {
        return Result.success(queryService.comments(id, page, size, userId(session)));
    }

    @PostMapping("/posts/{id}/comments")
    public Result<Map<String, Object>> addComment(@PathVariable long id,
                                                  @RequestBody Map<String, Object> body,
                                                  HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(forumService.addComment(id, user.getId(), body));
    }

    @DeleteMapping("/comments/{id}")
    public Result<Void> deleteComment(@PathVariable long id, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        forumService.deleteComment(id, user.getId(), "admin".equals(user.getRole()));
        return Result.success("已删除", null);
    }

    @PostMapping("/comments/{id}/like")
    public Result<Map<String, Object>> likeComment(@PathVariable long id, HttpSession session) {
        User user = user(session);
        if (user == null) {
            return Result.error(401, "请先登录");
        }
        return Result.success(forumService.toggleCommentLike(id, user.getId()));
    }

    /** 图片上传：优先 COS 的 forum/ 前缀，未配置或失败时回退本地 */
    @PostMapping("/upload")
    public Result<Map<String, String>> upload(@RequestParam("file") MultipartFile file,
                                              HttpSession session) throws IOException {
        if (user(session) == null) {
            return Result.error(401, "请先登录");
        }
        if (file == null || file.isEmpty()) {
            return Result.error(400, "请选择图片");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            return Result.error(400, "单张图片不能超过 5MB");
        }
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        String ext = extension(file.getOriginalFilename());
        if (!type.startsWith("image/") || !List.of(".jpg", ".jpeg", ".png", ".webp", ".gif").contains(ext)) {
            return Result.error(400, "只支持 jpg / png / webp / gif 图片");
        }

        Map<String, String> out = new LinkedHashMap<>();
        if (cosStorage.enabled()) {
            try {
                String name = cosStorage.upload(file, "forum/");
                String key = "forum/" + name;
                out.put("key", key);
                out.put("url", cosStorage.publicUrl(key));
                return Result.success(out);
            } catch (Exception e) {
                log.warn("[影迷圈] 图片上传 COS 失败，回退本地：{}", e.getMessage());
            }
        }
        String name = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
        File dir = new File(uploadDir);
        if (!dir.exists() && !dir.mkdirs()) {
            return Result.error(500, "上传目录不可用");
        }
        file.transferTo(new File(dir, name));
        out.put("key", name);
        out.put("url", "/uploads/" + name);
        return Result.success(out);
    }

    private String extension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.')).toLowerCase(Locale.ROOT);
    }

    private User user(HttpSession session) {
        Object value = session == null ? null : session.getAttribute("user");
        return value instanceof User u ? u : null;
    }

    private Integer userId(HttpSession session) {
        User user = user(session);
        return user == null ? null : user.getId();
    }
}
