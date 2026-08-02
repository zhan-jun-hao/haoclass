package com.haoclass.gateway.filter;

import com.haoclass.common.contants.RedisKey;
import com.haoclass.common.context.UserContext;
import com.haoclass.common.context.UserContextHeaders;
import com.haoclass.gateway.config.WhitelistProperties;
import com.haoclass.gateway.security.GatewayJwtTokenProvider;
import com.haoclass.gateway.security.GatewaySecurityProperties;
import com.haoclass.gateway.security.GatewayUserAuthStateService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关全局认证过滤器
 * <p>
 * 校验 JWT token → 检查 Redis 黑名单 → 校验 authVersion → 透传用户信息到下游。
 * </p>
 */
@Component
@RequiredArgsConstructor
public class AuthenticationGlobalFilter implements GlobalFilter, Ordered {

    private static final byte[] UNAUTHORIZED_BODY =
            "{\"code\":401,\"msg\":\"Login state expired, please log in again\",\"data\":null}"
                    .getBytes(StandardCharsets.UTF_8);

    private static final byte[] SERVICE_UNAVAILABLE_BODY =
            "{\"code\":503,\"msg\":\"Authentication service unavailable\",\"data\":null}"
                    .getBytes(StandardCharsets.UTF_8);

    private final GatewayJwtTokenProvider jwtTokenProvider;

    private final GatewaySecurityProperties securityProperties;

    private final GatewayUserAuthStateService userAuthStateService;

    private final ReactiveStringRedisTemplate redisTemplate;

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    private final WhitelistProperties whitelistProperties;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // gateway在请求头设置门禁
        ServerHttpRequest.Builder requestBuilder = trustedRequestBuilder(exchange);

        // 1.放行白名单
        if (isPublicRequest(exchange)) {
            ServerWebExchange whiteExchange = exchange.mutate().request(requestBuilder.build()).build();
            return chain.filter(whiteExchange);
        }

        String token = resolveToken(exchange);

        if (!StringUtils.hasText(token)) {
            return unauthorized(exchange);
        }

        try {
            UserContext userContext = jwtTokenProvider.parseUserContext(token);
            String jti = getJti(token);

            // 2. 检查 token 是否在黑名单中（已登出的 token）
            Mono<Boolean> blacklistCheck = jti != null ? redisTemplate.hasKey(RedisKey.tokenBlacklistKey(jti)) : Mono.just(false);

            return blacklistCheck.flatMap(inBlacklist -> {
                if (inBlacklist) {
                    return unauthorized(exchange);
                }
                // 3. 检查 Redis 中的用户认证状态（status + role + authVersion）
                return userAuthStateService.isValid(userContext)
                        .flatMap(valid -> {
                            if (!valid) {
                                return unauthorized(exchange);
                            }
                            requestBuilder.headers(headers -> {
                                headers.set(UserContextHeaders.USER_ID, userContext.userId().toString());
                                headers.set(UserContextHeaders.USER_ROLE, userContext.role().toString());
                            });
                            ServerWebExchange accessExchange = exchange.mutate().request(requestBuilder.build()).build();
                            return chain.filter(accessExchange);
                        });
            }).onErrorResume(e -> serviceUnavailable(exchange));
        } catch (JwtException | IllegalArgumentException e) {
            return unauthorized(exchange);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    /**
     * 构建可信请求：清除外部传入的用户信息头，设置内部密钥
     */
    private ServerHttpRequest.Builder trustedRequestBuilder(ServerWebExchange exchange) {
        return exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(UserContextHeaders.USER_ID);
                    headers.remove(UserContextHeaders.USER_ROLE);
                    headers.remove(UserContextHeaders.INTERNAL_SECRET);
                    headers.set(UserContextHeaders.INTERNAL_SECRET, securityProperties.getInternalSecret());
                });
    }

    /** 无需 token 的公开路径（不受 Nacos 配置覆盖） */
    private static final List<String> HARD_PUBLIC_PATHS = List.of(
            "/auth/login", "/auth/register", "/auth/refresh",
            "/api/auth/login", "/api/auth/register", "/api/auth/refresh"
    );

    /** 公开的 GET 路径（C 端课程浏览无需登录） */
    private static final List<String> PUBLIC_GET_PATHS = List.of(
            "/api/main/client/courses",
            "/api/main/client/courses/*",
            "/api/main/client/courses/*/episodes"
    );

    /**
     * 判断是否为公开请求（硬编码 + 白名单 + OPTIONS + 公开 GET）
     */
    private boolean isPublicRequest(ServerWebExchange exchange) {
        HttpMethod method = exchange.getRequest().getMethod();
        if (HttpMethod.OPTIONS.equals(method)) {
            return true;
        }

        String path = exchange.getRequest().getURI().getPath();

        // 硬编码公开路径
        if (HARD_PUBLIC_PATHS.stream().anyMatch(p -> pathMatcher.match(p, path))) {
            return true;
        }

        // 公开 GET 路径（课程浏览等）
        if (HttpMethod.GET.equals(method)
                && PUBLIC_GET_PATHS.stream().anyMatch(p -> pathMatcher.match(p, path))) {
            return true;
        }

        // Nacos 白名单
        if (whitelistProperties.getPaths()
                .stream().anyMatch(pattern -> pathMatcher.match(pattern, path))) {
            return true;
        }
        return false;
    }

    /**
     * 从请求头中提取 JWT token
     */
    private String resolveToken(ServerWebExchange exchange) {
        String header = jwtTokenProvider.getHeader();
        String tokenPrefix = jwtTokenProvider.getTokenPrefix();
        if (!StringUtils.hasText(header)) {
            return null;
        }

        String bearerToken = exchange.getRequest().getHeaders().getFirst(header);
        if (StringUtils.hasText(bearerToken) && StringUtils.hasText(tokenPrefix)
                && bearerToken.startsWith(tokenPrefix)) {
            return bearerToken.substring(tokenPrefix.length());
        }
        // 兼容无前缀的情况
        if (StringUtils.hasText(bearerToken)) {
            return bearerToken;
        }
        return null;
    }

    /**
     * 从 token 中获取 JTI（JWT ID），用于黑名单检查
     */
    private String getJti(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(Keys.hmacShaKeyFor(
                            jwtTokenProvider.getSigningKeyBytes()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.getId();
        } catch (Exception e) {
            return null;
        }
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        return writeError(exchange, HttpStatus.UNAUTHORIZED, UNAUTHORIZED_BODY);
    }

    private Mono<Void> serviceUnavailable(ServerWebExchange exchange) {
        return writeError(exchange, HttpStatus.SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE_BODY);
    }

    private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, byte[] body) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
