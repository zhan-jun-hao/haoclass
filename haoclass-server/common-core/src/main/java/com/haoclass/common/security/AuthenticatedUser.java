package com.haoclass.common.security;

/**
 * 已认证用户接口 — 提供 userId 和 role
 * <p>
 * 由 LoginUser 和 HeaderAuthenticatedUser 实现，
 * 方便在不同上下文中统一获取用户身份信息。
 * </p>
 */
public interface AuthenticatedUser {

    Long getUserId();

    Integer getRole();
}
