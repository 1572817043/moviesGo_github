package com.movie.ai.service;

import com.movie.ai.compliance.AiCompliance;
import com.movie.ai.compliance.PiiMasker;
import com.movie.ai.entity.AiComplianceLog;
import com.movie.ai.entity.AiReport;
import com.movie.ai.mapper.AiComplianceLogMapper;
import com.movie.ai.mapper.AiReportMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * AI 合规支撑：建表、内容安全命中留痕、举报受理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiComplianceService {

    private final JdbcTemplate jdbcTemplate;
    private final AiComplianceLogMapper complianceLogMapper;
    private final AiReportMapper reportMapper;
    private final PiiMasker piiMasker;

    @jakarta.annotation.PostConstruct
    public void initSchema() {
        try {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS ai_compliance_log (
                      id INT AUTO_INCREMENT PRIMARY KEY,
                      user_id INT NULL,
                      session_id VARCHAR(64) NULL,
                      direction VARCHAR(16) NOT NULL,
                      category VARCHAR(32) NOT NULL,
                      snippet VARCHAR(500) NULL,
                      create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      KEY idx_time (create_time)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS ai_report (
                      id INT AUTO_INCREMENT PRIMARY KEY,
                      user_id INT NULL,
                      type VARCHAR(32) NOT NULL,
                      content VARCHAR(1000) NOT NULL,
                      contact VARCHAR(100) NULL,
                      status VARCHAR(16) NOT NULL DEFAULT 'pending',
                      create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      KEY idx_status (status, create_time)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            log.info("AI 合规表检查完成");
        } catch (Exception e) {
            log.warn("AI 合规表初始化失败：{}", e.getMessage());
        }
    }

    /** 记录一次内容安全命中（片段脱敏、截断） */
    public void logHit(Integer userId, String sessionId, String direction, String category, String text) {
        try {
            AiComplianceLog row = new AiComplianceLog();
            row.setUserId(userId);
            row.setSessionId(sessionId);
            row.setDirection(direction);
            row.setCategory(category);
            String snippet = piiMasker.mask(text);
            row.setSnippet(snippet != null && snippet.length() > 480 ? snippet.substring(0, 480) : snippet);
            row.setCreateTime(LocalDateTime.now());
            complianceLogMapper.insert(row);
        } catch (Exception e) {
            log.warn("写内容安全日志失败：{}", e.getMessage());
        }
    }

    public AiReport submit(Integer userId, String type, String content, String contact) {
        AiReport r = new AiReport();
        r.setUserId(userId);
        r.setType(type == null || type.isBlank() ? "其他" : type);
        r.setContent(content);
        r.setContact(piiMasker.mask(contact));
        r.setStatus("pending");
        r.setCreateTime(LocalDateTime.now());
        reportMapper.insert(r);
        return r;
    }

    public long pendingCount() {
        return reportMapper.selectCount(null);
    }

    public java.util.List<AiReport> listMine(int userId) {
        return reportMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AiReport>()
                .eq(AiReport::getUserId, userId)
                .orderByDesc(AiReport::getCreateTime)
                .last("LIMIT 50"));
    }

    public java.util.List<AiReport> listAll() {
        return reportMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AiReport>()
                .orderByAsc(AiReport::getStatus)
                .orderByDesc(AiReport::getCreateTime)
                .last("LIMIT 200"));
    }

    public void handle(int id, String status) {
        AiReport r = reportMapper.selectById(id);
        if (r != null) {
            r.setStatus("handled".equalsIgnoreCase(status) ? "handled" : "pending");
            reportMapper.updateById(r);
        }
    }

    public int retentionDays() {
        return AiCompliance.RETENTION_DAYS;
    }
}
