package com.movie.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 轻量结构迁移：在其它启动任务查询影片表之前，先把新增字段与表补齐。
 * 只做幂等 ALTER / CREATE IF NOT EXISTS，已存在时静默跳过。
 */
@Component
@RequiredArgsConstructor
public class SchemaMigration {

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void migrate() {
        addColumns();
        createTables();
    }

    private void addColumns() {
        // 档期
        addColumn("ALTER TABLE movies ADD COLUMN run_start DATE NULL", "movies.run_start");
        addColumn("ALTER TABLE movies ADD COLUMN run_end DATE NULL", "movies.run_end");

        // 订单：支付/出票/完成时间、取票码、退款字段、优惠券抵扣
        addColumn("ALTER TABLE orders ADD COLUMN pay_time DATETIME NULL", "orders.pay_time");
        addColumn("ALTER TABLE orders ADD COLUMN ticket_time DATETIME NULL", "orders.ticket_time");
        addColumn("ALTER TABLE orders ADD COLUMN complete_time DATETIME NULL", "orders.complete_time");
        addColumn("ALTER TABLE orders ADD COLUMN ticket_code VARCHAR(12) NULL", "orders.ticket_code");
        addColumn("ALTER TABLE orders ADD COLUMN refund_fee DECIMAL(10,2) DEFAULT 0", "orders.refund_fee");
        addColumn("ALTER TABLE orders ADD COLUMN refund_amount DECIMAL(10,2) NULL", "orders.refund_amount");
        addColumn("ALTER TABLE orders ADD COLUMN refund_time DATETIME NULL", "orders.refund_time");
        addColumn("ALTER TABLE orders ADD COLUMN coupon_id INT NULL", "orders.coupon_id");
        addColumn("ALTER TABLE orders ADD COLUMN discount_amount DECIMAL(10,2) DEFAULT 0", "orders.discount_amount");
        addColumn("ALTER TABLE orders ADD COLUMN change_count INT DEFAULT 0", "orders.change_count");
        addColumn("ALTER TABLE orders ADD COLUMN change_time DATETIME NULL", "orders.change_time");
        addColumn("ALTER TABLE orders ADD COLUMN original_screening_id INT NULL", "orders.original_screening_id");
        addColumn("ALTER TABLE orders ADD COLUMN change_due DECIMAL(10,2) DEFAULT 0", "orders.change_due");
        addColumn("ALTER TABLE orders ADD COLUMN change_refund DECIMAL(10,2) DEFAULT 0", "orders.change_refund");
        addColumn("ALTER TABLE orders ADD COLUMN child_count INT DEFAULT 0", "orders.child_count");

        // 用户：会员等级与累计消费
        addColumn("ALTER TABLE users ADD COLUMN member_level VARCHAR(10) DEFAULT 'normal'", "users.member_level");
        addColumn("ALTER TABLE users ADD COLUMN total_spent DECIMAL(10,2) DEFAULT 0", "users.total_spent");

    }

    private void createTables() {
        // 发票
        createTable("""
                CREATE TABLE IF NOT EXISTS invoice (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  order_id INT NOT NULL,
                  user_id INT NOT NULL,
                  title_type VARCHAR(10) DEFAULT 'personal',
                  title VARCHAR(100) NOT NULL,
                  tax_no VARCHAR(40) NULL,
                  email VARCHAR(100) NULL,
                  amount DECIMAL(10,2) NULL,
                  status VARCHAR(12) DEFAULT 'pending',
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
                  issued_at DATETIME NULL,
                  UNIQUE KEY uk_invoice_order (order_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "invoice");

        // 站内通知
        createTable("""
                CREATE TABLE IF NOT EXISTS notification (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  user_id INT NOT NULL,
                  type VARCHAR(20) NULL,
                  title VARCHAR(100) NULL,
                  content VARCHAR(500) NULL,
                  link VARCHAR(200) NULL,
                  read_flag TINYINT DEFAULT 0,
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_notify_user (user_id, read_flag, create_time)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "notification");

        // 优惠券模板与用户券
        createTable("""
                CREATE TABLE IF NOT EXISTS coupon (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  name VARCHAR(60) NULL,
                  threshold DECIMAL(10,2) DEFAULT 0,
                  amount DECIMAL(10,2) NULL,
                  total INT DEFAULT 100,
                  claimed INT DEFAULT 0,
                  valid_days INT DEFAULT 30,
                  status VARCHAR(10) DEFAULT 'active',
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "coupon");
        createTable("""
                CREATE TABLE IF NOT EXISTS user_coupon (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  user_id INT NOT NULL,
                  coupon_id INT NOT NULL,
                  status VARCHAR(10) DEFAULT 'unused',
                  order_id INT NULL,
                  expire_at DATETIME NULL,
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_user_coupon (user_id, coupon_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "user_coupon");

        // 评论点赞与回复
        createTable("""
                CREATE TABLE IF NOT EXISTS review_like (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  review_id INT NOT NULL,
                  user_id INT NOT NULL,
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_review_like (review_id, user_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "review_like");
        createTable("""
                CREATE TABLE IF NOT EXISTS review_reply (
                  id INT PRIMARY KEY AUTO_INCREMENT,
                  review_id INT NOT NULL,
                  user_id INT NOT NULL,
                  content VARCHAR(500) NULL,
                  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_reply_review (review_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """, "review_reply");
    }

    private void addColumn(String sql, String name) {
        try {
            jdbcTemplate.execute(sql);
            System.out.println("[SchemaMigration] 已新增 " + name);
        } catch (Exception ignored) {
            // 字段已存在
        }
    }

    private void createTable(String sql, String name) {
        try {
            jdbcTemplate.execute(sql);
        } catch (Exception e) {
            System.out.println("[SchemaMigration] 建表失败 " + name + ": " + e.getMessage());
        }
    }
}
