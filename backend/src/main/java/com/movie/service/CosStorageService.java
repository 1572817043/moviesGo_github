package com.movie.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * 腾讯云 COS 上传（v5 签名，不引 SDK）。
 * 密钥通过环境变量注入，未配置时 enabled() 为 false，调用方回退本地磁盘。
 */
@Slf4j
@Service
public class CosStorageService {

    @Value("${app.cos.secret-id:}")
    private String secretId;

    @Value("${app.cos.secret-key:}")
    private String secretKey;

    @Value("${app.cos.bucket:}")
    private String bucket;

    @Value("${app.cos.region:}")
    private String region;

    @Value("${app.cos.poster-prefix:movie_uploads/}")
    private String posterPrefix;

    @Value("${app.cos.trailer-prefix:trailers/}")
    private String trailerPrefix;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public boolean enabled() {
        return notBlank(secretId) && notBlank(secretKey) && notBlank(bucket) && notBlank(region);
    }

    public String posterPrefix() {
        return posterPrefix;
    }

    public String trailerPrefix() {
        return trailerPrefix;
    }

    /** 对象公开访问地址（桶为公有读）；未配置 COS 时返回空串 */
    public String publicUrl(String key) {
        if (!enabled() || key == null || key.isBlank()) {
            return "";
        }
        return "https://" + host() + "/" + key;
    }

    /** 上传并返回对象名（不含前缀），与数据库里 poster_path/trailer_path 的存法一致 */
    public String upload(MultipartFile file, String prefix) throws IOException {
        String ext = "";
        String original = file.getOriginalFilename();
        if (original != null && original.contains(".")) {
            ext = original.substring(original.lastIndexOf('.')).toLowerCase();
        }
        String name = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
        uploadBytes(file.getBytes(), prefix + name, file.getContentType());
        return name;
    }

    public void uploadBytes(byte[] data, String key, String contentType) throws IOException {
        if (!enabled()) {
            throw new IOException("COS 未配置");
        }
        String host = host();
        String path = "/" + key;
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://" + host + path))
                .header("Authorization", authorization("put", path))
                .header("Content-Type", contentType == null ? "application/octet-stream" : contentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(data))
                .timeout(Duration.ofSeconds(180))
                .build();
        HttpResponse<String> response = send(request);
        if (response.statusCode() / 100 != 2) {
            throw new IOException("COS 返回 " + response.statusCode() + " " + brief(response.body()));
        }
    }

    /** 删除对象；失败只记日志，不影响主流程 */
    public void delete(String prefix, String name) {
        if (!enabled() || !notBlank(name)) {
            return;
        }
        try {
            String host = host();
            String path = "/" + prefix + name;
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://" + host + path))
                    .header("Authorization", authorization("delete", path))
                    .DELETE()
                    .timeout(Duration.ofSeconds(30))
                    .build();
            HttpResponse<String> response = send(request);
            if (response.statusCode() / 100 != 2 && response.statusCode() != 404) {
                log.warn("[COS] 删除 {} 失败：{} {}", name, response.statusCode(), brief(response.body()));
            }
        } catch (Exception e) {
            log.warn("[COS] 删除 {} 异常：{}", name, e.getMessage());
        }
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("COS 请求被中断");
        }
    }

    private String authorization(String method, String path) {
        long now = Instant.now().getEpochSecond();
        String keyTime = now + ";" + (now + 3600);
        String host = host();
        String httpString = method + "\n" + path + "\n\nhost=" + host + "\n";
        String stringToSign = "sha1\n" + keyTime + "\n" + sha1(httpString) + "\n";
        String signKey = hmacSha1(secretKey, keyTime);
        String signature = hmacSha1(signKey, stringToSign);
        return "q-sign-algorithm=sha1&q-ak=" + secretId
                + "&q-sign-time=" + keyTime + "&q-key-time=" + keyTime
                + "&q-header-list=host&q-url-param-list=&q-signature=" + signature;
    }

    private String host() {
        return bucket + ".cos." + region + ".myqcloud.com";
    }

    private String sha1(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            return hex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA1 不可用", e);
        }
    }

    private String hmacSha1(String key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return hex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA1 不可用", e);
        }
    }

    private String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String brief(String body) {
        if (body == null) {
            return "";
        }
        return body.length() > 120 ? body.substring(0, 120) : body;
    }
}
