package com.haoclass.common.context;

import com.haoclass.common.security.AuthenticatedUser;

/**
 * 用户上下文持有者 — 基于 ThreadLocal
 * <p>
 * 在请求进入 Gateway 时设置，在请求结束时清理。
 * 存储当前请求的 userId、traceId 和用户信息，方便业务代码在任何地方获取。
 * </p>
 *
 * <pre>
 * 使用方式：
 *   // 设置（Gateway Filter 中）
 *   UserContextHolder.set(userId, traceId);
 *
 *   // 获取（业务代码任意位置）
 *   Long userId = UserContextHolder.getUserId();
 *   String traceId = UserContextHolder.getTraceId();
 *
 *   // 设置用户信息（feign 拦截器中使用）
 *   UserContextHolder.setUser(authenticatedUser);
 *
 *   // 清理（请求结束后）
 *   UserContextHolder.clear();
 * </pre>
 */
public final class UserContextHolder {

    private UserContextHolder() {}

    /** 存储 userId */
    private static final ThreadLocal<Long> USER_ID_HOLDER = new ThreadLocal<>();

    /** 存储 traceId */
    private static final ThreadLocal<String> TRACE_ID_HOLDER = new ThreadLocal<>();

    /** 存储用户信息（feign 调用时传递） */
    private static final ThreadLocal<AuthenticatedUser> USER_HOLDER = new ThreadLocal<>();

    /**
     * 设置当前请求的用户上下文
     *
     * @param userId  用户 ID
     * @param traceId 链路追踪 ID
     */
    public static void set(Long userId, String traceId) {
        USER_ID_HOLDER.set(userId);
        TRACE_ID_HOLDER.set(traceId);
    }

    /**
     * 获取当前请求的用户 ID
     *
     * @return userId，未设置时返回 null
     */
    public static Long getUserId() {
        return USER_ID_HOLDER.get();
    }

    /**
     * 获取当前请求的链路追踪 ID
     *
     * @return traceId，未设置时返回 null
     */
    public static String getTraceId() {
        return TRACE_ID_HOLDER.get();
    }

    /**
     * 设置当前请求的已认证用户信息
     *
     * @param user 已认证用户
     */
    public static void setUser(AuthenticatedUser user) {
        USER_HOLDER.set(user);
    }

    /**
     * 获取当前请求的已认证用户信息
     *
     * @return 已认证用户，未设置时返回 null
     */
    public static AuthenticatedUser getUser() {
        return USER_HOLDER.get();
    }

    /**
     * 获取当前用户 ID，未登录时抛出异常
     */
    public static Long getRequiredUserId() {
        Long userId = USER_ID_HOLDER.get();
        if (userId == null) {
            throw new IllegalStateException("用户未登录");
        }
        return userId;
    }

    /**
     * 清理 ThreadLocal，防止内存泄漏
     * <p>
     * 必须在请求结束后调用（通常在 Filter 的 finally 块中）。
     * </p>
     */
    public static void clear() {
        USER_ID_HOLDER.remove();
        TRACE_ID_HOLDER.remove();
        USER_HOLDER.remove();
    }
}
