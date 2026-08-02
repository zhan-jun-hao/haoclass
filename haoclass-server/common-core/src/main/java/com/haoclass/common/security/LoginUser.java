package com.haoclass.common.security;

import lombok.Builder;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 登录用户 — 实现 Spring Security 的 UserDetails + AuthenticatedUser
 * <p>
 * 用于 JWT 生成和 Spring Security 上下文。
 * </p>
 */
@Getter
@Builder
public class LoginUser implements UserDetails, AuthenticatedUser {

    /**
     * 用户 ID
     */
    private final Long userId;

    /**
     * 用户名（手机号）
     */
    private final String username;

    /**
     * 昵称
     */
    private final String nickname;

    /**
     * 密文密码
     */
    private final String password;

    /**
     * 角色：0=普通用户 1=管理员
     */
    private final Integer role;

    /**
     * 状态：0=禁用 1=正常
     */
    private final Integer status;

    /**
     * 权限列表 — 由 role 自动计算
     */
    @Builder.Default
    private final List<GrantedAuthority> authorities = List.of();

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // 根据 role 动态计算权限，确保与 role 字段一致
        return List.of(new SimpleGrantedAuthority(
                Objects.equals(role, 1) ? "ROLE_ADMIN" : "ROLE_USER"));
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public Long getUserId() {
        return userId;
    }

    /**
     * 账号过期 true表示不过期
     */
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    /**
     * 账号锁定 true表示不锁定
     */
    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    /**
     * 密码过期 true表示不过期
     */
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return Objects.equals(status, 1);
    }
}
