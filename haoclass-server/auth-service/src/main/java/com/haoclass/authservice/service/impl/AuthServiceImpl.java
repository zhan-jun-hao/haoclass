package com.haoclass.authservice.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.haoclass.authservice.config.SecurityUser;
import com.haoclass.authservice.entity.User;
import com.haoclass.authservice.mapper.UserMapper;
import com.haoclass.authservice.service.AuthService;
import com.haoclass.common.contants.RedisKey;
import com.haoclass.common.context.UserAuthStateConstants;
import com.haoclass.common.result.Result;
import com.haoclass.common.result.TokenResult;
import com.haoclass.common.security.LoginUser;
import com.haoclass.common.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate stringRedisTemplate;
    // Spring Security 认证管理器 — 自动调用 UserDetailsService + PasswordEncoder 完成校验
    private final AuthenticationManager authenticationManager;

    @Override
    public Result<Void> register(String username, String password, String nickname) {
        // 检查手机号是否已注册（username 即手机号）
        Long count = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getPhone, username));
        if (count > 0) {
            return Result.fail("手机号已注册");
        }

        User user = new User();
        user.setPhone(username);
        user.setPassword(passwordEncoder.encode(password));
        user.setNickname(nickname != null ? nickname : username);
        // 默认角色：普通用户 0=普通用户 1=管理员
        user.setRole(0);
        user.setStatus(1);

        userMapper.insert(user);
        log.info("用户注册成功: phone={}", username);
        return Result.success();
    }

    @Override
    public Result<TokenResult> login(String username, String password) {
        // 使用 Spring Security 的 AuthenticationManager 自动校验用户名和密码
        // 内部会调用 UserDetailsService.loadUserByUsername() → DaoAuthenticationProvider 比对密码
        // 1. 创建认证令牌
        UsernamePasswordAuthenticationToken authToken =
                new UsernamePasswordAuthenticationToken(username, password);
        Authentication authentication;
        try {
            // 2. 交给 Security 自动认证
            //    ↓ 自动做了：
            //    a. 调用 UserDetailsService.loadUserByUsername()
            //    b. 返回 SecurityUser（含密码、状态、权限）
            //    c. 用 PasswordEncoder 比对密码
            //    d. 检查 isEnabled()、isAccountNonLocked()...
            authentication = authenticationManager.authenticate(authToken);

        } catch (BadCredentialsException e) {
            // 密码错误
            return Result.fail("用户名或密码错误");
        } catch (DisabledException e) {
            // 账号被禁用
            return Result.fail("账号已被禁用");
        } catch (Exception e) {
            log.error("登录认证异常: {}", e.getMessage(), e);
            return Result.fail("登录失败");
        }

        // 认证成功，从 principal 中提取用户信息
        SecurityUser securityUser = (SecurityUser) authentication.getPrincipal();

        // 获取或初始化 Redis 中的认证版本号（用于批量踢人下线）
        Long authVersion = getOrInitAuthVersion(securityUser.getUserId());

        // 构建登录用户信息
        LoginUser loginUser = LoginUser.builder()
                .userId(securityUser.getUserId())
                .username(securityUser.getUsername())
                .nickname(securityUser.getNickname())
                .role(securityUser.getRole())
                .status(1)
                .build();

        // 生成 token（携带 authVersion）
        String accessToken = JwtUtil.generateAccessToken(loginUser, authVersion);
        String refreshToken = JwtUtil.generateRefreshToken(loginUser, authVersion);

        // refresh_token 存入 Redis（单设备登录：同一用户新登录会覆盖旧 refresh_token）
        String refreshTokenKey = RedisKey.refreshTokenKey(securityUser.getUserId());
        stringRedisTemplate.opsForValue()
                .set(refreshTokenKey, refreshToken, JwtUtil.REFRESH_TOKEN_EXPIRE, TimeUnit.MILLISECONDS);

        // 更新 Redis 中的用户认证状态（status + role，authVersion 由 getOrInitAuthVersion 管理，不在此处覆盖）
        updateUserAuthState(securityUser.getUserId(), securityUser.getRole());

        log.info("用户登录成功: userId={}, username={}, role={}, authVersion={}",
                securityUser.getUserId(), username, securityUser.getRole(), authVersion);

        TokenResult result = TokenResult.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .expiresIn(JwtUtil.ACCESS_TOKEN_EXPIRE / 1000)
                .tokenType("Bearer")
                .build();

        return Result.success(result);
    }

    @Override
    public Result<TokenResult> refreshToken(String refreshToken) {
        // 校验 refresh_token
        if (refreshToken == null || refreshToken.isBlank()) {
            return Result.unauthorized("refresh_token 不能为空");
        }

        Claims claims = JwtUtil.validateAndGetClaims(refreshToken);
        if (claims == null) {
            return Result.unauthorized("refresh_token 无效");
        }

        // 必须是 refresh 类型的 token
        if (!JwtUtil.TOKEN_TYPE_REFRESH.equals(JwtUtil.getTokenType(claims))) {
            return Result.unauthorized("token 类型不正确，需要 refresh_token");
        }

        Long userId = JwtUtil.getUserId(claims);
        if (userId == null) {
            return Result.unauthorized("token 中缺少用户信息");
        }

        // 检查 Redis 中是否存在该 refresh_token
        String redisKey = RedisKey.refreshTokenKey(userId);
        String storedToken = stringRedisTemplate.opsForValue().get(redisKey);
        if (storedToken == null || !storedToken.equals(refreshToken)) {
            return Result.unauthorized("refresh_token 已失效或已过期");
        }

        // 查询用户是否仍然有效
        User user = userMapper.selectById(userId);
        if (user == null || user.getStatus() == 0) {
            // 清理 Redis 中的 refresh_token
            stringRedisTemplate.delete(redisKey);
            return Result.fail("用户不存在或已被禁用");
        }

        // 获取当前 authVersion
        Long authVersion = JwtUtil.getAuthVersion(claims);

        // 签发新的 access_token + 新的 refresh_token（refresh 轮转）
        LoginUser loginUser = LoginUser.builder()
                .userId(user.getId())
                .username(user.getPhone())
                .nickname(user.getNickname())
                .role(user.getRole())
                .status(user.getStatus())
                .build();

        String newAccessToken = JwtUtil.generateAccessToken(loginUser, authVersion);
        String newRefreshToken = JwtUtil.generateRefreshToken(loginUser, authVersion);

        // 更新 Redis 中的 refresh_token
        stringRedisTemplate.opsForValue()
                .set(redisKey, newRefreshToken, JwtUtil.REFRESH_TOKEN_EXPIRE, TimeUnit.MILLISECONDS);

        log.info("token 刷新成功: userId={}", userId);

        TokenResult result = TokenResult.builder()
                .accessToken(newAccessToken)
                .refreshToken(newRefreshToken)
                .expiresIn(JwtUtil.ACCESS_TOKEN_EXPIRE / 1000)
                .tokenType("Bearer")
                .build();

        return Result.ok(result);
    }

    @Override
    public Result<Void> logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Result.ok();
        }

        Claims claims = JwtUtil.parseToken(rawToken);
        if (claims == null) {
            return Result.success();
        }

        // 删除 Redis 中的 refresh_token
        Long userId = JwtUtil.getUserId(claims);
        if (userId != null) {
            stringRedisTemplate.delete(RedisKey.refreshTokenKey(userId));
        }

        // access_token 加入黑名单
        String jti = claims.getId();
        long remainingMs = JwtUtil.getRemainingMs(rawToken);
        if (jti != null && remainingMs > 0) {
            String blacklistKey = RedisKey.tokenBlacklistKey(jti);
            stringRedisTemplate.opsForValue()
                    .set(blacklistKey, "1", remainingMs, TimeUnit.MILLISECONDS);
        }

        log.info("用户登出成功: userId={}", userId);
        return Result.success();
    }

    @Override
    public Result<Void> batchLogout(Long userId) {
        if (userId == null) {
            return Result.fail("用户 ID 不能为空");
        }

        // 递增 authVersion → 旧 token 中的版本号不再匹配 → 网关拒绝
        String key = UserAuthStateConstants.key(userId);
        Long newVersion = stringRedisTemplate.opsForHash()
                .increment(key, UserAuthStateConstants.FIELD_AUTH_VERSION, 1);

        // 同时删除 refresh_token，使其无法刷新
        stringRedisTemplate.delete(RedisKey.refreshTokenKey(userId));

        log.info("批量踢人下线成功: userId={}, newAuthVersion={}", userId, newVersion);
        return Result.ok();
    }

    /**
     * 获取或初始化 Redis 中的认证版本号
     * <p>
     * authVersion 存储在 Redis Hash 中，key = haoclass:auth:user:<userId>
     * 批量踢人下线：递增 authVersion → 所有旧 token 中版本号不匹配 → 网关拒绝请求
     * </p>
     */
    private Long getOrInitAuthVersion(Long userId) {
        String key = UserAuthStateConstants.key(userId);
        // 如果 Hash 中还没有 authVersion，初始化为当前时间戳
        String existingVersion = (String) stringRedisTemplate.opsForHash()
                .get(key, UserAuthStateConstants.FIELD_AUTH_VERSION);
        if (existingVersion != null) {
            return Long.valueOf(existingVersion);
        }
        // 初始化：使用当前时间戳作为版本号，putIfAbsent 保证并发安全
        long version = System.currentTimeMillis();
        Boolean absent = stringRedisTemplate.opsForHash()
                .putIfAbsent(key, UserAuthStateConstants.FIELD_AUTH_VERSION, String.valueOf(version));
        if (Boolean.FALSE.equals(absent)) {
            // 并发时另一个线程先写入了，读取它的值
            String concurrentVersion = (String) stringRedisTemplate.opsForHash()
                    .get(key, UserAuthStateConstants.FIELD_AUTH_VERSION);
            return concurrentVersion != null ? Long.valueOf(concurrentVersion) : version;
        }
        return version;
    }

    /**
     * 更新 Redis 中的用户认证状态
     * <p>
     * 存储 status、role、authVersion，供 Gateway 校验
     * </p>
     */
    /**
     * 更新 Redis 中的用户认证状态（status + role）
     * <p>
     * 注意：不写入 authVersion，避免并发登录覆盖 batchLogout 递增的版本号。
     * authVersion 仅由 getOrInitAuthVersion（初始化）和 batchLogout（递增）管理。
     * </p>
     */
    private void updateUserAuthState(Long userId, Integer role) {
        String key = UserAuthStateConstants.key(userId);
        Map<String, String> state = new HashMap<>();
        state.put(UserAuthStateConstants.FIELD_STATUS, String.valueOf(UserAuthStateConstants.ENABLED_STATUS));
        state.put(UserAuthStateConstants.FIELD_ROLE, String.valueOf(role));
        stringRedisTemplate.opsForHash().putAll(key, state);
    }
}
