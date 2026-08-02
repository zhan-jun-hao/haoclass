# 代码审查报告 — common-security → auth-service 重构

**分支:** `review-fixes`  
**日期:** 2026-08-02  
**审查范围:** `common-security` 模块溶解，类迁移到 `common-core` 和新建的 `auth-service`

---

## 修复清单（共10项）

### 1. 🔴 MainServiceApplication 的 scanBasePackages 丢失了 main 包的扫描

**文件:** `main-service/.../MainServiceApplication.java`  
**问题:** `scanBasePackages = {"com.haoclass.common"}` 替换了默认扫描，`com.haoclass.main.*` 下所有 Bean 丢失。  
**修复:** 加上 `"com.haoclass.main"`，改为 `scanBasePackages = {"com.haoclass.main", "com.haoclass.common"}`

### 2. 🔴 CommonSecurityProperties.internalSecret 没有默认值

**文件:** `common-core/.../feign/CommonSecurityProperties.java`  
**问题:** 旧版有默认值 `"haoclass-internal-request-secret-change-me"`，新版返回 null，所有下游服务拒绝内部请求。  
**修复:** 恢复默认值 `private String internalSecret = "haoclass-internal-request-secret-change-me"`

### 3. 🔴 Gateway 删除了公开课程列表的匿名访问

**文件:** `gateway-service/.../filter/AuthenticationGlobalFilter.java`、`auth-service/.../config/CommonSecurityAutoConfiguration.java`  
**问题:** 旧版 PUBLIC_GET_PATHS（允许不登录 GET 浏览课程）被删除，WhitlistProperties 也没有这些路径。  
**修复:** 
- Gateway 恢复 `PUBLIC_GET_PATHS` 常量和 `HttpMethod.GET` 判断逻辑
- CommonSecurityAutoConfiguration 增加 `HttpMethod.GET` 放行 `/api/main/client/courses/**`

### 4. 🟠 updateUserAuthState() 和 batchLogout() 存在竞态条件

**文件:** `auth-service/.../service/impl/AuthServiceImpl.java`  
**问题:** `updateUserAuthState` 用 `putAll` 覆盖整个 Redis Hash，并发登录会把 batchLogout 递增的 authVersion 覆盖回旧值。  
**修复:** `updateUserAuthState` 不再写入 authVersion，authVersion 仅由 `getOrInitAuthVersion`（初始化）和 `batchLogout`（递增）管理。

### 5. 🟠 HeaderAuthenticationFilter 里 ThreadLocal 没清理

**文件:** `auth-service/.../filter/HeaderAuthenticationFilter.java`  
**问题:** `UserContextHolder.setUser()` 设置了但 `doFilterInternal` 没有 finally 清理，ThreadLocal 残留导致跨请求数据串扰。  
**修复:** 用 `try { ... } finally { UserContextHolder.clear(); }` 包裹。

### 6. 🟠 TraceContextHolder 丢失了 MDC 集成

**文件:** `common-core/.../trace/TraceContextHolder.java`  
**问题:** 旧版调 `MDC.put()` 让 traceId 出现在日志里，新版只用 ThreadLocal，下游服务日志丢 traceId。  
**修复:** `getOrCreateTraceId` 里加 `MDC.put()`，`clear()` 里加 `MDC.remove()`。

### 7. 🟠 @EnableMethodSecurity 整个项目都没了

**文件:** `auth-service/.../config/CommonSecurityAutoConfiguration.java`  
**问题:** 旧版两个地方都有 `@EnableMethodSecurity`（CommonSecurityAutoConfiguration + main-service SecurityConfig），全部删除且新版没补。  
**修复:** 新版 CommonSecurityAutoConfiguration 加上 `@EnableMethodSecurity`。

### 8. 🟡 JwtUtil.SECRET 硬编码，和 Gateway 配置各走各的

**文件:** `common-core/.../utils/JwtUtil.java`、`gateway-service/.../security/JwtProperties.java`  
**问题:** auth-service 用 JwtUtil 硬编码常量签发 token，Gateway 从配置读密钥验证。JwtProperties 新版也删了默认值，改配置后两边不一致。  
**修复:** 
- JwtProperties 恢复默认值 `secret = "haoclass-jwt-secret-key-must-be-at-least-32-bytes"` 和 `issuer = "haoclass"`
- JwtUtil 加注释警告此密钥为编译期常量，生产环境应改为配置注入

### 9. 🟡 coupon-service 有重复 import

**文件:** 
- `coupon-service/.../CouponTemplateApplicationServiceImpl.java`（4次重复）
- `coupon-service/.../ClientMyCouponApplicationServiceImpl.java`（2次重复）
- `coupon-service/.../InnerUserCouponApplicationServiceImpl.java`（2次重复）
- `coupon-service/.../CouponTemplateServiceImpl.java`（3次重复）

**问题:** 批量替换导入时插入了重复的 `import com.haoclass.common.context.UserContextHolder;`，编译报错。  
**修复:** 清理所有文件，每个 import 只保留1次。

### 10. 🟡 getOrInitAuthVersion() 初始化非原子

**文件:** `auth-service/.../service/impl/AuthServiceImpl.java`  
**问题:** HGET 判空 → HSET 写入不是原子操作，两个并发首次登录可能互相覆盖，导致 token 版本号不一致被网关拒绝。  
**修复:** 用 `putIfAbsent` 替代 `put`，并发时读取先写入的值。
