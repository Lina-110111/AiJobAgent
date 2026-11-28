# 接口限流（网关限流等价实现）说明

> 项目：AiJobAgent-Backend（Spring Boot 3 + Spring Data Redis）
> 对应作业：有限资源高并发逻辑 **① 网关怎么配置限流的参数**。
> 说明：本工程是单体 Spring Boot，**没有独立网关模块**（无 Spring Cloud Gateway / Nginx / Sentinel）。
> 因此限流在应用内以「拦截器 + Redis 计数」落地，限流参数与网关限流一一对应；
> 若部署到独立网关，同一套参数（阈值、窗口、维度、拒绝策略）直接搬到网关配置即可。

---

## 一、改动总览

### 新增文件（5 个 Java + 1 个 Lua）

| 文件 | 位置 | 作用 |
|---|---|---|
| `RateLimit.java` | `modules/ratelimit/annotation/` | 限流注解：阈值、窗口、维度三个参数 |
| `RateLimitService.java` | `modules/ratelimit/service/` | Redis Lua 计数服务，判断是否放行 |
| `RateLimitInterceptor.java` | `modules/ratelimit/interceptor/` | MVC 拦截器：解析注解、组装限流键、超限写 429 |
| `RateLimitWebConfig.java` | `modules/ratelimit/config/` | 注册拦截器到 Spring MVC |
| `RateLimitDemoController.java` | `modules/ratelimit/controller/` | 答辩演示接口 |
| `rate_limit.lua` | `src/main/resources/lua/` | 固定窗口计数脚本（原子 INCR + EXPIRE） |

### 修改文件（2 个，纯增量）

| 文件 | 改动 |
|---|---|
| `ResultCode.java` | 新增业务码 `TOO_MANY_REQUESTS(42900, "请求过于频繁，请稍后再试")` |
| `application.yml` | 新增 `app.rate-limit.enabled` 总开关（环境变量 `RATE_LIMIT_ENABLED`，默认 true） |

> 原有安全过滤器链、业务 Service、Redis 原子性模块、Kafka 消息模块均未改动。

---

## 二、核心实现

### 1. 注解参数（等价网关限流配置项）

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    int limit() default 10;                 // 窗口内最大次数（阈值）
    int windowSeconds() default 1;          // 统计窗口（秒）
    Dimension dimension() default Dimension.USER; // 限流维度：USER / IP
}
```

### 2. Lua 计数脚本（`lua/rate_limit.lua`）

```lua
local current = redis.call('INCR', KEYS[1])
if current == 1 then
    redis.call('EXPIRE', KEYS[1], ARGV[2])   -- 首次访问才设过期，避免永久计数
end
if current > tonumber(ARGV[1]) then
    return 0                                  -- 超限
end
return 1                                      -- 放行
```

- `INCR` 与 `EXPIRE` 在一段脚本内原子执行，避免「键没设过期导致永久计数」和并发计数不准。
- 计数键带 TTL，窗口结束 Redis 自动清除，不会残留脏键。

### 3. 拦截器处理流程

1. 非 `HandlerMethod`（静态资源等）直接放行；方法上没有 `@RateLimit` 直接放行，不影响原有业务。
2. 按维度组装限流键：`ratelimit:{维度}:{身份}:{方法}:{路径}`，不同接口、不同身份互不影响。
   - `USER` 维度：取登录用户 ID；取不到登录态（未登录）自动回退到来源 IP。
   - `IP` 维度：取 `request.getRemoteAddr()`。
3. 调用 `RateLimitService.tryAcquire(...)`；超限返回 HTTP **429**，响应体走统一 `Result` 结构：

```json
{ "code": 42900, "message": "请求过于频繁，请稍后再试", "data": null, "timestamp": 1732270210000 }
```

---

## 三、网关限流参数对照表

| 网关限流概念 | 本工程对应配置 / 实现 | 说明 |
|---|---|---|
| 阈值（QPS / 次数上限） | `@RateLimit(limit = n)` | 窗口内允许的最大访问次数 |
| 时间窗口 | `@RateLimit(windowSeconds = n)` | 计数统计窗口长度 |
| 限流维度 | `dimension = USER / IP` | 按用户、按 IP；网关层还可按接口、租户、角色 |
| 全局开关 | `app.rate-limit.enabled` | 紧急关闭限流，拦截器直接放行 |
| 白名单 | 未登录回退 IP；可在拦截器内扩展角色/IP 白名单 | 网关层通常放内部 IP、管理员、内部服务 |
| 拒绝策略 | 超限返回 429 + 统一提示文案 | 网关层可选：直接拒绝、排队等待、降级兜底页面 |
| 限流存储 | Redis 计数（`StringRedisTemplate` + Lua） | 多副本部署时各实例共享计数，避免单机限流器只护一个 JVM |

---

## 四、常见限流算法对比（答辩扩展）

| 算法 | 原理 | 优点 | 缺点 | 适用 |
|---|---|---|---|---|
| 固定窗口计数（本工程） | 按固定时间段计数，超阈值拒绝 | 实现最简单、占用少 | 临界窗口可能出现双倍突刺 | 普通接口、教学演示 |
| 滑动窗口（ZSET） | 用有序集合记录每次访问时间戳，窗口内滚动统计 | 平滑、无临界突刺 | 内存与实现成本略高 | 对突刺敏感的接口 |
| 令牌桶 | 桶按固定速率补令牌，请求取到令牌才放行 | 允许一定突发流量，整体匀速 | 需要维护桶容量与补充速率 | 网关入口通用限流 |
| 漏桶 | 请求进入桶，按固定速率流出处理 | 流出绝对平滑 | 突发流量也会被排队/丢弃 | 保护下游、削峰 |

> 本工程选固定窗口是为了演示参数与链路；若要替换为令牌桶/滑动窗口，只需改 `RateLimitService` 内部实现，
> 注解参数、拦截器、429 响应都不用动。

---

## 五、演示接口速查（答辩直接用）

```
GET /api/rate-limit/demo
```

- 规则：10 秒内同一 IP 最多访问 5 次，第 6 次起返回 **429**。
- 该接口在认证保护下，需带登录 token（演示账号 student01 / counselor01 / hr01 / admin01，密码 123456）。
- 压测方式：连续刷新 / 连续请求 6 次，前 5 次返回 20000，第 6 次返回 42900 与 HTTP 429。

---

## 六、运行与编译验证

### 前置条件

1. Redis 启动（本机 6378，应用配置见 `spring.data.redis`）。
2. JDK 17+（pom compiler release 17）。

### 启动 / 构建

```powershell
# 后端目录（能看到 pom.xml、settings.xml）
$env:JAVA_HOME="D:\Program Files\Java\jdk-24"
& "D:\env\apache-maven-3.9.16\bin\mvn.cmd" -s settings.xml "-Dmaven.test.skip=true" spring-boot:run
```

### 编译验证记录

- 结果：**BUILD SUCCESS**，主代码 106 个源文件编译通过，0 error（新增限流类无类型/语法错误）。
- 说明：测试类编译失败为既有问题，主代码不受影响；启动/编译均跳过测试编译。

---

## 七、改动文件清单（本机绝对路径）

**新增**：
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\modules\ratelimit\annotation\RateLimit.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\modules\ratelimit\service\RateLimitService.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\modules\ratelimit\interceptor\RateLimitInterceptor.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\modules\ratelimit\config\RateLimitWebConfig.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\modules\ratelimit\controller\RateLimitDemoController.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\resources\lua\rate_limit.lua`

**修改**：
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\java\com\campus\jobagent\common\api\ResultCode.java`
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\src\main\resources\application.yml`

**本文件**：
- `D:\软工\11.19AiJobAgent-Backend\11.19AiJobAgent-Backend\AiJobAgent-Backend\RATE_LIMIT_CHANGELOG.md`
