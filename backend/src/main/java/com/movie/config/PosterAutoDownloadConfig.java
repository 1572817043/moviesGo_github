package com.movie.config;

import com.movie.util.PosterDownloader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class PosterAutoDownloadConfig implements CommandLineRunner {

    private final PosterDownloader posterDownloader;

    @Override
    @Order(100)
    public void run(String... args) {
        log.info("========== 开始自动下载电影海报 ==========");
        posterDownloader.downloadAllPosters();
        log.info("========== 海报下载任务完成 ==========");
    }
}
