package com.movie.config;

import com.movie.util.TrailerDownloader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class TrailerAutoDownloadConfig implements CommandLineRunner {

    private final TrailerDownloader trailerDownloader;

    @Override
    @Order(200)
    public void run(String... args) {
        log.info("========== 开始自动下载电影预告片 ==========");
        trailerDownloader.downloadAllTrailers();
        log.info("========== 预告片下载任务完成 ==========");
    }
}