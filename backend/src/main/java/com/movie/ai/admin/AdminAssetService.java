package com.movie.ai.admin;

import com.movie.service.CosStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 管理端 AI 上片的资源落盘：海报/预告片优先写 COS，失败回退本地 movie_uploads。
 * 与 MovieController 的上传策略保持一致，前端只看文件名，由 posterUrl/trailerUrl 拼地址。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminAssetService {

    private final CosStorageService cosStorage;

    @Value("${file.upload-dir}")
    private String uploadDir;

    public String savePoster(byte[] data, String subjectId) throws IOException {
        return save(data, posterName(subjectId), cosStorage.posterPrefix(), "image/jpeg");
    }

    public String saveTrailer(byte[] data, String subjectId) throws IOException {
        return save(data, trailerName(subjectId), cosStorage.trailerPrefix(), "video/mp4");
    }

    /** 上架失败时清理已上传的孤儿对象，失败只记日志 */
    public void deleteQuietly(String name, boolean trailer) {
        if (name == null || name.isBlank()) {
            return;
        }
        try {
            if (cosStorage.enabled()) {
                cosStorage.delete(trailer ? cosStorage.trailerPrefix() : cosStorage.posterPrefix(), name);
            }
        } catch (Exception e) {
            log.warn("[AI上片] 清理资源失败 {}：{}", name, e.getMessage());
        }
        try {
            File file = new File(uploadDir, name);
            if (file.exists()) {
                Files.deleteIfExists(file.toPath());
            }
        } catch (Exception ignored) {
            // 本地文件清理失败不影响业务
        }
    }

    private String save(byte[] data, String name, String prefix, String contentType) throws IOException {
        if (data == null || data.length == 0) {
            throw new IOException("资源内容为空");
        }
        if (cosStorage.enabled()) {
            try {
                cosStorage.uploadBytes(data, prefix + name, contentType);
                return name;
            } catch (Exception e) {
                log.warn("[AI上片] COS 上传失败，回退本地：{}", e.getMessage());
            }
        }
        Path dir = Path.of(uploadDir);
        Files.createDirectories(dir);
        Files.write(dir.resolve(name), data);
        return name;
    }

    private static String posterName(String subjectId) {
        String id = subjectId == null || !subjectId.matches("\\d+") ? "0" : subjectId;
        return "ai_" + id + "_" + System.currentTimeMillis() + ".jpg";
    }

    private static String trailerName(String subjectId) {
        String id = subjectId == null || !subjectId.matches("\\d+") ? "0" : subjectId;
        return "ai_" + id + "_" + System.currentTimeMillis() + ".mp4";
    }
}
