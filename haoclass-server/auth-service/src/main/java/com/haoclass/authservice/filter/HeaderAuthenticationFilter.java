package com.haoclass.authservice.filter;

import com.haoclass.common.feign.CommonSecurityProperties;
import com.haoclass.authservice.context.HeaderAuthenticatedUser;
import com.haoclass.authservice.context.SecurityRole;
import com.haoclass.common.context.UserContextHeaders;
import com.haoclass.common.context.UserContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

@Component
@AllArgsConstructor
public class HeaderAuthenticationFilter extends OncePerRequestFilter {

    private final CommonSecurityProperties securityProperties;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            if (SecurityContextHolder.getContext().getAuthentication() == null && isTrustedRequest(request)) {
                authenticate(request);
            }
            filterChain.doFilter(request, response);
        } finally {
            UserContextHolder.clear();
        }
    }

    /**
     * 校验request的内部密钥 是否来自gateway
     * @param request
     * @return
     */
    private boolean isTrustedRequest(HttpServletRequest request) {
        String internalSecret = request.getHeader(UserContextHeaders.INTERNAL_SECRET);
        return StringUtils.hasText(internalSecret)
                && Objects.equals(internalSecret, securityProperties.getInternalSecret());
    }

    private void authenticate(HttpServletRequest request) {
        String userIdHeader = request.getHeader(UserContextHeaders.USER_ID);
        String roleHeader = request.getHeader(UserContextHeaders.USER_ROLE);
        if (!StringUtils.hasText(userIdHeader) || !StringUtils.hasText(roleHeader)) {
            return;
        }

        try {
            Long userId = Long.valueOf(userIdHeader);
            Integer role = Integer.valueOf(roleHeader);
            SecurityRole securityRole = SecurityRole.of(role);
            if (securityRole == null) {
                return;
            }
            HeaderAuthenticatedUser principal = new HeaderAuthenticatedUser(userId, role);
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            principal,
                            null,
                            List.of(new SimpleGrantedAuthority(securityRole.getAuthority()))
                    );
            SecurityContextHolder.getContext().setAuthentication(authentication);
            // 同时存入 UserContextHolder，供 feign 拦截器使用
            UserContextHolder.setUser(principal);
        } catch (NumberFormatException ignored) {
            SecurityContextHolder.clearContext();
        }
    }
}
