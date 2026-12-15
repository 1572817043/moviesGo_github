package com.movie.config;

import com.movie.interceptor.AdminInterceptor;
import com.movie.interceptor.LoginInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final LoginInterceptor loginInterceptor;
    private final AdminInterceptor adminInterceptor;

    @Value("${file.upload-dir}")
    private String uploadDir;

    @Bean
    @Primary
    public CookieSerializer cookieSerializer(
            @Value("${app.cookie.same-site:lax}") String sameSite,
            @Value("${app.cookie.secure:false}") boolean secure) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        // 原来硬编码 SameSite=None + Secure：浏览器只对 localhost 放行 Secure cookie，
        // 换局域网 IP 访问（答辩投影/换设备）会全线登录失效。
        // 默认 lax + 非 secure 覆盖 HTTP 演示环境；跨域 HTTPS 部署时
        // 设 COOKIE_SAMESITE=none 且 COOKIE_SECURE=true。
        serializer.setSameSite(sameSite);
        serializer.setUseSecureCookie(secure);
        serializer.setCookiePath("/");
        return serializer;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);

        registry.addMapping("/uploads/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "OPTIONS")
                .allowCredentials(false)
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(loginInterceptor)
                .addPathPatterns("/api/orders/**")
                // 座位占用是公开只读数据，未登录也能在选座页看到座位图
                .excludePathPatterns("/api/orders/screening/**")
                .addPathPatterns("/api/auth/logout")
                .addPathPatterns("/api/users/*/password")
                // 支付需要登录，但不需要管理员（原来挂在 admin 拦截器上，
                // 普通用户 POST /api/payment/pay/{id} 一律 403）
                .addPathPatterns("/api/payment/**");

        registry.addInterceptor(adminInterceptor)
                .addPathPatterns("/api/movies/**")
                .addPathPatterns("/api/screenings/**")
                .addPathPatterns("/api/posters/**")
                .addPathPatterns("/api/orders/admin/**")
                .addPathPatterns("/api/users/**")
                .addPathPatterns("/api/admin/**")
                .addPathPatterns("/api/operation-logs/**")
                .addPathPatterns("/api/hall-layouts/**")
                .addPathPatterns("/api/genres/**")
                .addPathPatterns("/api/ai/admin/**")
                .excludePathPatterns("/api/users/*/password");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations("file:" + uploadDir + "/");
    }
}
