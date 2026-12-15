package com.movie.ai.admin;

import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 预告片后台下载任务。
 *
 * <p>豆瓣预告片普遍 20～60MB，若在聊天请求里同步下载会让页面等半分钟，
 * 因此草案生成后异步抓取；管理员可以先核对排期、先确认上架，
 * 下载完成后自动回填影片的 trailer_path。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrailerJobService {

    private static final long MAX_BYTES = 200L * 1024 * 1024;
    private static final long JOB_TTL_MS = 30 * 60 * 1000L;

    private final DoubanMovieService douban;
    private final AdminAssetService assetService;
    private final MovieMapper movieMapper;

    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "ai-trailer-download");
        thread.setDaemon(true);
        return thread;
    });

    public record Job(String status, String trailerPath, String message, long at) {
    }

    public String start(AdminMovieDraftStore.Draft draft, String videoUrl) {
        if (videoUrl == null || videoUrl.isBlank()) {
            return null;
        }
        cleanup();
        String jobId = UUID.randomUUID().toString().replace("-", "");
        jobs.put(jobId, new Job("RUNNING", null, "预告片下载中", System.currentTimeMillis()));
        executor.submit(() -> run(jobId, draft, videoUrl));
        return jobId;
    }

    public Job status(String jobId) {
        if (jobId == null || jobId.isBlank()) {
            return null;
        }
        Job job = jobs.get(jobId);
        if (job == null) {
            return null;
        }
        if (job.at() + JOB_TTL_MS < System.currentTimeMillis()) {
            jobs.remove(jobId);
            return null;
        }
        return job;
    }

    private void run(String jobId, AdminMovieDraftStore.Draft draft, String videoUrl) {
        try {
            byte[] data = douban.download(videoUrl, MAX_BYTES);
            String name = assetService.saveTrailer(data, draft.getSubjectId());
            draft.setTrailerPath(name);
            Integer movieId = draft.getCommittedMovieId();
            if (movieId != null) {
                Movie patch = new Movie();
                patch.setId(movieId);
                patch.setTrailerPath(name);
                patch.setUpdateTime(LocalDateTime.now());
                movieMapper.updateById(patch);
            }
            jobs.put(jobId, new Job("READY", name,
                    "预告片已就绪（" + Math.round(data.length / 1024.0 / 1024.0) + "MB）",
                    System.currentTimeMillis()));
            log.info("[AI上片] 预告片下载完成：{} {}MB", name, data.length / 1024 / 1024);
        } catch (Exception e) {
            jobs.put(jobId, new Job("FAILED", null,
                    "预告片下载失败：" + brief(e.getMessage()), System.currentTimeMillis()));
            log.warn("[AI上片] 预告片下载失败：{}", e.getMessage());
        }
    }

    private void cleanup() {
        if (jobs.size() < 30) {
            return;
        }
        long now = System.currentTimeMillis();
        jobs.entrySet().removeIf(entry -> entry.getValue().at() + JOB_TTL_MS < now);
    }

    private static String brief(String message) {
        if (message == null || message.isBlank()) {
            return "网络异常";
        }
        return message.length() > 80 ? message.substring(0, 80) : message;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
