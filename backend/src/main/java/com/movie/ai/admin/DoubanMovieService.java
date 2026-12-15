package com.movie.ai.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 豆瓣只读检索：搜索候选、读取影片资料、下载海报/预告片。
 *
 * <p>只用于管理端「AI 上片」的资料补全。豆瓣没有公开 API，这里走移动端
 * rexxar 接口（返回 JSON，比解析 HTML 稳），搜索走 subject_suggest。
 * 结果缓存 10 分钟，避免管理员反复改条件时触发 403。</p>
 */
@Slf4j
@Service
public class DoubanMovieService {

    private static final String UA_PC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String UA_MOBILE =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) "
                    + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1";
    /** 豆瓣详情缓存时长 */
    private static final long CACHE_TTL_MS = 10 * 60 * 1000L;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(JsonNode value, long expireAt) {
    }

    /** 搜索候选影片，返回豆瓣条目编号、片名、年份、海报与类型 */
    public List<Map<String, Object>> suggest(String keyword) throws Exception {
        String key = "suggest:" + keyword;
        JsonNode array = cached(key);
        if (array == null) {
            String url = "https://movie.douban.com/j/subject_suggest?q="
                    + URLEncoder.encode(keyword, StandardCharsets.UTF_8);
            array = getJson(url, false);
            putCache(key, array);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return result;
        }
        for (JsonNode item : array) {
            String type = item.path("type").asText("");
            String id = item.path("id").asText("");
            String title = item.path("title").asText("");
            if (title.isBlank() || !id.matches("\\d+")) {
                continue;
            }
            // 豆瓣 suggest 会把剧集、综艺也混进来，管理端上片只要电影
            if (!type.isBlank() && !"movie".equals(type)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("subjectId", id);
            row.put("title", title);
            row.put("year", item.path("year").asText(""));
            row.put("posterUrl", item.path("img").asText(""));
            row.put("subtitle", item.path("sub_title").asText(""));
            row.put("doubanUrl", "https://movie.douban.com/subject/" + id + "/");
            result.add(row);
            if (result.size() >= 8) {
                break;
            }
        }
        return result;
    }

    /** 读取一部影片的完整资料，含简介、导演、主演、时长与预告片直链 */
    public Map<String, Object> detail(String subjectId) throws Exception {
        if (subjectId == null || !subjectId.matches("\\d+")) {
            throw new IllegalArgumentException("豆瓣条目编号不正确");
        }
        String key = "detail:" + subjectId;
        JsonNode node = cached(key);
        if (node == null) {
            String url = "https://m.douban.com/rexxar/api/v2/movie/" + subjectId + "?for_mobile=1";
            node = getJson(url, true);
            if (node == null || node.path("title").asText("").isBlank()) {
                throw new IllegalStateException("豆瓣没有返回这部影片的资料，请换个片名或用「电影录入」手动添加");
            }
            putCache(key, node);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subjectId", subjectId);
        out.put("title", node.path("title").asText(""));
        out.put("originalTitle", node.path("original_title").asText(""));
        out.put("year", node.path("year").asText(""));
        out.put("posterUrl", node.path("pic").path("large").asText(
                node.path("cover_url").asText("")));
        out.put("rating", node.path("rating").path("value").asDouble(0));
        out.put("genres", joinNames(node.path("genres")));
        out.put("countries", joinNames(node.path("countries")));
        out.put("directors", joinPeople(node.path("directors")));
        out.put("actors", joinPeople(node.path("actors"), 8));
        out.put("intro", node.path("intro").asText(""));
        out.put("duration", parseDuration(node.path("durations")));
        out.put("releaseDate", releaseDate(node));
        out.put("pubdate", joinNames(node.path("pubdate")));
        out.put("isTv", node.path("is_tv").asBoolean(false));
        out.put("doubanUrl", "https://movie.douban.com/subject/" + subjectId + "/");
        out.put("trailers", trailers(node.path("trailers")));
        return out;
    }

    /** 下载海报/预告片字节；超过上限直接拒绝，避免把内存打满 */
    public byte[] download(String url, long maxBytes) throws Exception {
        if (url == null || !url.startsWith("http")) {
            throw new IllegalArgumentException("资源地址不正确");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(150))
                .header("User-Agent", UA_PC)
                .header("Referer", "https://movie.douban.com/")
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("豆瓣资源返回 " + response.statusCode());
        }
        byte[] body = response.body();
        if (body == null || body.length == 0) {
            throw new IllegalStateException("豆瓣资源为空");
        }
        if (body.length > maxBytes) {
            throw new IllegalStateException("资源超过大小上限");
        }
        return body;
    }

    private JsonNode cached(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.expireAt() < System.currentTimeMillis()) {
            cache.remove(key);
            return null;
        }
        return entry.value();
    }

    private void putCache(String key, JsonNode value) {
        if (cache.size() > 200) {
            cache.clear();
        }
        cache.put(key, new CacheEntry(value, System.currentTimeMillis() + CACHE_TTL_MS));
    }

    /**
     * 发请求并解析 JSON。豆瓣偶尔 403/418，换一份 UA 再试一次；
     * 连续失败就把原因抛给上层，由 AI 如实告诉管理员，而不是编资料。
     */
    private JsonNode getJson(String url, boolean mobile) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", attempt == 0 ? (mobile ? UA_MOBILE : UA_PC) : UA_PC)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Referer", mobile ? "https://m.douban.com/" : "https://movie.douban.com/")
                        .GET()
                        .build();
                HttpResponse<String> response = http.send(request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int code = response.statusCode();
                if (code == 200) {
                    String body = response.body();
                    String trimmed = body == null ? "" : body.trim();
                    // 首字符必须是对象或数组的开括号（字符码 123 / 91）
                    int first = trimmed.isEmpty() ? 0 : trimmed.charAt(0);
                    if (first != 123 && first != 91) {
                        throw new IllegalStateException("豆瓣返回了非 JSON 内容");
                    }
                    return mapper.readTree(body);
                }
                if (code == 403 || code == 418 || code == 429) {
                    last = new IllegalStateException("豆瓣限流（" + code + "）");
                    Thread.sleep(400L * (attempt + 1));
                    continue;
                }
                throw new IllegalStateException("豆瓣返回 " + code);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                last = e;
                if (attempt == 0) {
                    Thread.sleep(250);
                }
            }
        }
        log.warn("[豆瓣] 请求失败 {}：{}", url, last == null ? "未知" : last.getMessage());
        throw new IllegalStateException("豆瓣暂时不可用，请稍后重试，或在「电影录入」里手动填写");
    }

    private static String joinNames(JsonNode array) {
        if (array == null || !array.isArray()) {
            return "";
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : array) {
            String text = item.isTextual() ? item.asText() : item.path("name").asText("");
            if (!text.isBlank()) {
                values.add(text.trim());
            }
        }
        return String.join(" / ", values);
    }

    private static String joinPeople(JsonNode array) {
        return joinPeople(array, 12);
    }

    private static String joinPeople(JsonNode array, int limit) {
        if (array == null || !array.isArray()) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (JsonNode item : array) {
            String name = item.path("name").asText("");
            if (!name.isBlank()) {
                names.add(name.trim());
            }
            if (names.size() >= limit) {
                break;
            }
        }
        return String.join(" / ", names);
    }

    private static Integer parseDuration(JsonNode durations) {
        if (durations == null || !durations.isArray() || durations.isEmpty()) {
            return null;
        }
        String text = durations.get(0).asText("");
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\\d{2,3})").matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : null;
    }

    private static String releaseDate(JsonNode node) {
        String direct = node.path("release_date").asText("");
        if (direct.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return direct;
        }
        String pubdate = node.path("pubdate").isArray() && !node.path("pubdate").isEmpty()
                ? node.path("pubdate").get(0).asText("") : "";
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\\d{4}-\\d{2}-\\d{2})").matcher(pubdate);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static List<Map<String, Object>> trailers(JsonNode array) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return result;
        }
        for (JsonNode item : array) {
            String video = item.path("video_url").asText("");
            if (video.isBlank()) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", item.path("title").asText(""));
            row.put("type", item.path("type_name").asText(""));
            row.put("runtime", item.path("runtime").asText(""));
            row.put("fileSize", item.path("file_size").asLong(0));
            row.put("videoUrl", video);
            row.put("coverUrl", item.path("cover_url").asText(""));
            result.add(row);
        }
        // 正片预告优先，花絮排后面；最多保留 3 条给模型挑
        result.sort((a, b) -> Boolean.compare(
                !"预告片".equals(String.valueOf(a.get("type"))),
                !"预告片".equals(String.valueOf(b.get("type")))));
        return result.size() > 3 ? new ArrayList<>(result.subList(0, 3)) : result;
    }
}
