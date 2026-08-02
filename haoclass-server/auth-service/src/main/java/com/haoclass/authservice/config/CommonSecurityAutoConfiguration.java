package com.haoclass.authservice.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.haoclass.authservice.filter.HeaderAuthenticationFilter;
import com.haoclass.authservice.filter.TraceIdFilter;
import com.haoclass.authservice.handler.CommonAccessDeniedHandler;
import com.haoclass.authservice.handler.CommonAuthenticationEntryPoint;
import com.haoclass.common.feign.CommonSecurityProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * 公共 Security 自动配置 — 所有服务自动加载
 * <p>
 * 通过 META-INF/spring/...AutoConfiguration.imports 注册，任何依赖 auth-service 的模块
 * 都会自动获得：禁用 form/httpBasic 的 SecurityFilterChain、Header 认证、异常 JSON 处理。
 * 无需下游服务写一行代码。
 * </p>
 */
@AutoConfiguration
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
public class CommonSecurityAutoConfiguration {

    /* ==================== Handler ==================== */

    @Bean
    @ConditionalOnMissingBean
    public CommonAuthenticationEntryPoint commonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new CommonAuthenticationEntryPoint(objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public CommonAccessDeniedHandler commonAccessDeniedHandler(ObjectMapper objectMapper) {
        return new CommonAccessDeniedHandler(objectMapper);
    }

    /* ==================== Filter ==================== */

    @Bean
    @ConditionalOnMissingBean
    public HeaderAuthenticationFilter headerAuthenticationFilter(CommonSecurityProperties securityProperties) {
        return new HeaderAuthenticationFilter(securityProperties);
    }

    @Bean
    @ConditionalOnMissingBean
    public TraceIdFilter traceIdFilter() {
        return new TraceIdFilter();
    }

    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilterRegistration(TraceIdFilter filter) {
        FilterRegistrationBean<TraceIdFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<HeaderAuthenticationFilter> disableHeaderFilterReg(HeaderAuthenticationFilter filter) {
        FilterRegistrationBean<HeaderAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /* ==================== SecurityFilterChain ==================== */

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    public SecurityFilterChain commonSecurityFilterChain(
            HttpSecurity http,
            HeaderAuthenticationFilter headerAuthenticationFilter,
            CommonAuthenticationEntryPoint authenticationEntryPoint,
            CommonAccessDeniedHandler accessDeniedHandler) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/error").permitAll()
                        .requestMatchers("/auth/login", "/auth/register", "/auth/refresh").permitAll()
                        .requestMatchers("/api/*/inner/**").permitAll()
                        .requestMatchers("/api/pay/notify/**").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/main/client/courses",
                                "/api/main/client/courses/*",
                                "/api/main/client/courses/*/episodes").permitAll()
                        .requestMatchers("/api/*/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterBefore(headerAuthenticationFilter, AnonymousAuthenticationFilter.class)
                .build();
    }
}
