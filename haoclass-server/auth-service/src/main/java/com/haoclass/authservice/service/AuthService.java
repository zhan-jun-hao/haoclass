package com.haoclass.authservice.service;

import com.haoclass.common.result.Result;
import com.haoclass.common.result.TokenResult;

/**
 * 认证服务接口
 */
public interface AuthService {

    /**
     * 用户注册
     */
    Result<Void> register(String username, String password, String nickname);

    /**
     * 用户登录
     */
    Result<TokenResult> login(String username, String password);

    /**
     * 刷新 access_token
     */
    Result<TokenResult> refreshToken(String refreshToken);

    /**
     * 登出（单个设备）
     */
    Result<Void> logout(String accessToken);

    /**
     * 批量踢人下线 — 递增 Redis 中的 authVersion
     * <p>
     * 调用后，该用户所有旧的 access_token 和 refresh_token 都会失效。
     * </p>
     */
    Result<Void> batchLogout(Long userId);
}
