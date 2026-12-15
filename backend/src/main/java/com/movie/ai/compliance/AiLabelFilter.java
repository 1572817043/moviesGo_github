package com.movie.ai.compliance;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 给所有 /api/ai/** 响应加机器可读的 AI 标识头（隐式标识的接口层表达）。
 * 显式标识（“内容由 AI 生成”）由返回体字段与前端徽标承担。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class AiLabelFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (request.getRequestURI().startsWith("/api/ai/")) {
            response.setHeader("X-AI-Generated", "true");
            response.setHeader("X-AI-Notice", "AI-generated content for reference only");
        }
        chain.doFilter(request, response);
    }
}
