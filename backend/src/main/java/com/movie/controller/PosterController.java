package com.movie.controller;

import com.movie.common.Result;
import com.movie.entity.Movie;
import com.movie.service.CosStorageService;
import com.movie.service.MovieService;
import com.movie.service.PosterAssetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/posters")
@RequiredArgsConstructor
public class PosterController {

    private final MovieService movieService;
    private final CosStorageService cosStorage;
    private final PosterAssetService posterAssetService;

    @Value("${file.upload-dir}")
    private String uploadDir;

    @GetMapping
    public Result<List<Movie>> list() {
        return Result.success(movieService.list());
    }

    /** 海报资产分页：关键字、海报状态、档期状态、排序 */
    @GetMapping("/page")
    public Result<Map<String, Object>> page(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "24") int size,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String posterStatus,
                                            @RequestParam(required = false) String runStatus,
                                            @RequestParam(required = false) String sort) {
        return Result.success(posterAssetService.page(page, size, keyword, posterStatus, runStatus, sort));
    }

    @PostMapping("/upload")
    public Result<Movie> upload(@RequestParam Integer movieId,
                                @RequestParam MultipartFile poster) throws IOException {
        Movie movie = movieService.getById(movieId);
        if (movie == null) {
            return Result.error(404, "电影不存在");
        }
        String filename = saveFile(poster);
        movie.setPosterPath(filename);
        movieService.updateById(movie);
        return Result.success("上传成功", movie);
    }

    @PutMapping("/{movieId}")
    public Result<Movie> replace(@PathVariable Integer movieId,
                                 @RequestParam MultipartFile poster) throws IOException {
        Movie movie = movieService.getById(movieId);
        if (movie == null) {
            return Result.error(404, "电影不存在");
        }
        String filename = saveFile(poster);
        deleteFile(movie.getPosterPath());
        movie.setPosterPath(filename);
        movieService.updateById(movie);
        return Result.success("替换成功", movie);
    }

    @DeleteMapping("/{movieId}")
    public Result<Void> delete(@PathVariable Integer movieId) {
        Movie movie = movieService.getById(movieId);
        if (movie == null) {
            return Result.error(404, "电影不存在");
        }
        deleteFile(movie.getPosterPath());
        movie.setPosterPath(null);
        movieService.updateById(movie);
        return Result.success("删除成功", null);
    }

    private String saveFile(MultipartFile file) throws IOException {
        if (cosStorage.enabled()) {
            try {
                return cosStorage.upload(file, cosStorage.posterPrefix());
            } catch (Exception e) {
                log.warn("[海报上传] COS 失败，回退本地：{}", e.getMessage());
            }
        }
        File dir = new File(uploadDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String originalFilename = file.getOriginalFilename();
        String ext = "";
        if (originalFilename != null && originalFilename.contains(".")) {
            ext = originalFilename.substring(originalFilename.lastIndexOf("."));
        }
        String filename = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
        file.transferTo(new File(dir, filename));
        return filename;
    }

    private void deleteFile(String filename) {
        if (filename == null || filename.isEmpty()) {
            return;
        }
        if (cosStorage.enabled()) {
            cosStorage.delete(cosStorage.posterPrefix(), filename);
        }
        File file = new File(uploadDir, filename);
        if (file.exists()) {
            file.delete();
        }
    }
}
