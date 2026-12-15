package com.movie.util;

import com.movie.entity.Movie;
import com.movie.mapper.MovieMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@Slf4j
@Component
public class TrailerDownloader {

    @Value("${file.upload-dir}")
    private String uploadDir;

    private final MovieMapper movieMapper;

    public TrailerDownloader(MovieMapper movieMapper) {
        this.movieMapper = movieMapper;
    }

    public void downloadAllTrailers() {
        try {
            Path downloadDir = Paths.get(uploadDir, "download");
            if (!Files.exists(downloadDir)) {
                Files.createDirectories(downloadDir);
                log.info("创建预告片目录: {}", downloadDir);
            }

            List<Movie> movies = movieMapper.selectList(null);
            log.info("预告片处理完成: {} 部电影", movies.size());
            log.info("真实预告片(.mp4)请手动放入 {} 目录", downloadDir.toAbsolutePath());
        } catch (Exception e) {
            log.error("处理预告片时发生错误", e);
        }
    }
}