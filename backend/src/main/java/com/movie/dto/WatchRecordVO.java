package com.movie.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WatchRecordVO {
    private Integer id;
    private Integer movieId;
    private String title;
    private String genre;
    private String posterPath;
    private Integer rating;
    private Integer favorite;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime watchedAt;
    private String source;
}
