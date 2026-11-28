# Redis 原子性改造说明

> 项目：AiJobAgent-Backend（Spring Boot 3.5.6 + Spring Data Redis）
> 目标：补齐"有限资源下扛高并发"作业中，**② 事务 WATCH 乐观锁 / ③ Lua 脚本 / ④ Redisson 分布式锁** 这三块缺失的原子性手段；并修复验证码"取出即删"两步操作的并发漏洞。

---

## 一、改动总览

### 新增文件（4 个 Java + 2 个 Lua）

| 文件 | 位置 | 对应作业点 |
|---|---|---|
| `RedissonConfig.java` | `src/main/java/com/campus/jobagent/config/` | ④ |
| `RedisAtomicService.java` | `src/main/java/com/campus/jobagent/modules/redis/service/` | ②③④⑤ 核心 |
| `RedisAtomicDemoController.java` | `src/main/java/com/campus/jobagent/modules/redis/controller/` | 演示接口 |
| `DeductResult.java` | `src/main/java/com/campus/jobagent/modules/redis/dto/` | 返回值 DTO |
| `take_once.lua` + `stock_deduct.lua` | `src/main/resources/lua/` | ③ |

### 修改文件（4 个）

| 文件 | 改动 |
|---|---|
| `pom.xml` | 加 `redisson 3.52.0` 依赖（只引核心包，避免与 Spring Data Redis 版本耦合） |
| `CaptchaService.java` | 原 `takeOnce()` 是 `get + delete` 两步 → 改调 `redisAtomicService.takeOnce()`（Lua 原子） |
| `SmsService.java` | `validateCode()` 同上 |
| `EmailService.java` | `validateCode()` 同上 |

> 本版本源码目录为标准布局 `src/main/java/com/campus/jobagent/`，不存在重复源码，无需做目录清理。

---

## 二、四种原子性手段对照（核心实现）

统一用"库存扣减"作为业务场景：必须做到 **"判断库存 + 扣减" 之间不被其他请求插入**，否则超卖。

### ① 单命令天然原子（已有，无改动）

Redis 单线程执行命令，以下都是天然原子的：

| 命令 | 已用位置 |
|---|---|
| `SET k v EX seconds` | `LoginSessionService` 存会话、`CaptchaService` 存验证码、`SmsService`/`EmailService` 存验证码 |
| `INCR` / `DECRBY` | `LoginSessionService.opsForValue().decrement()` |
| `DEL` | 登出时删会话、验证码一次性消费 |

**局限**：单步操作原子，但"先 GET 再判断 再 SET"是多条命令，中间会被并发请求插入，产生竞态。

---

### ② WATCH + MULTI/EXEC 乐观锁（新增）

**原理**：WATCH 监视一个键，MULTI 开始排队命令，EXEC 提交时如果被监视的键在期间被改过，**整个事务直接放弃执行**（返回 null，不是回滚，是根本没执行）。

> ⚠️ Redis 事务**不支持回滚**：如果队列中某条命令语法正确但运行时出错（比如对字符串做 INCR），那条命令会失败，但之前已经排队执行的命令不会撤销。这是和 MySQL 事务的关键区别。

**代码**（`RedisAtomicService.deductByWatch`，完整代码见 Java 文件）：

```java
for (int attempt = 1; attempt <= WATCH_MAX_RETRY; attempt++) {
    Integer result = redisTemplate.execute(new SessionCallback<Integer>() {
        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Integer execute(RedisOperations operations) {
            operations.watch(DEMO_STOCK_KEY);          // ① 监视
            String raw = (String) operations.opsForValue().get(DEMO_STOCK_KEY);
            if (raw == null) { operations.unwatch(); return -2; }
            int stock = Integer.parseInt(raw);
            if (stock < qty) { operations.unwatch(); return -1; }
            operations.multi();                         // ② 开始排队
            operations.opsForValue().decrement(DEMO_STOCK_KEY, qty);  // ③ 入队
            List<?> execResult = operations.exec();     // ④ 提交
            // exec 返回 null = WATCH 的键被改过 → 整个事务放弃
            return execResult == null || execResult.isEmpty() ? WATCH_CONFLICT : stock - qty;
        }
    });
    if (result != WATCH_CONFLICT) return okOrFail(result, attempt);
}
return fail("乐观锁冲突超过重试上限");
```

**关键点**：WATCH、MULTI、EXEC 必须在**同一条 Redis 连接**上执行，所以用 `SessionCallback` 绑定连接。

**确定性演示**（`watchAbortDemo`）：在事务 EXEC 之前主动写同一个键 → EXEC 返回 null，扣减没生效。

```
GET /api/redis/atomic/watch-demo
```

---

### ③ Lua 脚本 EVAL（新增）

**原理**：Redis 执行 EVAL 期间**不会插入其他客户端的命令**，脚本内的多条命令整体原子。

**脚本 1** — `resources/lua/take_once.lua`（一次性消费，替换原有 `get + delete` 两步）：

```lua
local value = redis.call('GET', KEYS[1])
if value then
    redis.call('DEL', KEYS[1])
end
return value
```

Java 调用：

```java
// 在 CaptchaService / SmsService / EmailService 中原先：
//   String v = get(k); if (v != null) delete(k);
// 现在改为：
String saved = redisAtomicService.takeOnce(key);  // Lua 原子 GET+DEL
```

**脚本 2** — `resources/lua/stock_deduct.lua`（库存原子扣减）：

```lua
local current = tonumber(redis.call('GET', KEYS[1]))
if current == nil then return -2 end          -- 键不存在
local qty = tonumber(ARGV[1])
if current < qty then return -1 end           -- 库存不足
return redis.call('DECRBY', KEYS[1], qty)     -- 一次 EVAL 完成判断+扣减
```

Java 调用：

```java
Long result = redisTemplate.execute(STOCK_DEDUCT_SCRIPT, List.of(DEMO_STOCK_KEY), String.valueOf(qty));
// -2 键不存在 / -1 库存不足 / >=0 剩余库存
```

---

### ④ Redisson 分布式锁（新增）

**原理**：用 Redis 的原子指令 `SET key value NX PX milliseconds` 加锁，再用 Lua 脚本做续期（看门狗）和释放（判断持有者再删），把跨 JVM 的临界区包起来。

**配置**（`RedissonConfig.java`，复用现有的 `spring.data.redis.*`，不新增配置项）：

```java
@Bean(destroyMethod = "shutdown")
public RedissonClient redissonClient(RedisProperties properties) {
    Config config = new Config();
    SingleServerConfig server = config.useSingleServer()
            .setAddress("redis://" + properties.getHost() + ":" + properties.getPort())
            .setPassword(passwordOrNull(properties.getPassword()))
            .setDatabase(properties.getDatabase());
    return Redisson.create(config);
}
```

**代码**（`deductByLock`）：

```java
RLock lock = redissonClient.getLock(DEMO_STOCK_LOCK_KEY);
boolean locked = false;
try {
    locked = lock.tryLock(1, 3, TimeUnit.SECONDS);   // 等 1s、持锁 3s
    if (!locked) return fail("获取分布式锁超时");
    // 临界区：判断 + 扣减
    String raw = redisTemplate.opsForValue().get(DEMO_STOCK_KEY);
    int stock = Integer.parseInt(raw);
    if (stock < qty) return fail("库存不足");
    redisTemplate.opsForValue().decrement(DEMO_STOCK_KEY, qty);
    return DeductResult.ok(stock - qty, 1);
} finally {
    if (locked && lock.isHeldByCurrentThread()) lock.unlock();
}
```

---

### ⑤ 方案对比

| 手段 | 原子性范围 | 优点 | 缺点 | 适用场景 |
|---|---|---|---|---|
| ① 单命令 | 一条命令 | 零成本、原生支持 | 多步组合非原子 | INCR 计数、SET+EX 设置 |
| ② WATCH + MULTI/EXEC | 同连接内多步 | 不用加锁、不阻塞 | 无回滚、冲突要重试、必须同连接 | 冲突少的读多写少场景 |
| ③ Lua 脚本 | 脚本内多步 | 原子性最强、无锁、无重试 | 脚本要在 Redis 内跑（不能查 DB）、调试不便 | 判断+写 合并为一段逻辑 |
| ④ Redisson 分布式锁 | 整个临界区 | 跨服务/JVM、支持复杂临界区 | 有锁开销、死锁风险（必须 finally unlock） | 跨服务互斥、复杂写逻辑 |

**并发压测对比接口**：

```
POST /api/redis/atomic/benchmark?stock=20&threads=100&qty=1
```

返回示例（反例会超卖，Lua 和 Redisson 不会）：

```json
{
  "初始库存": 20,
  "并发线程数": 100,
  "每次扣减": 1,
  "无原子控制（反例）": { "成功次数": 100, "实际扣减": 47, "是否超卖": true },
  "Lua 脚本":          { "成功次数": 20,  "实际扣减": 20, "是否超卖": false },
  "Redisson 分布式锁": { "成功次数": 20,  "实际扣减": 20, "是否超卖": false }
}
```

---

## 三、业务侧集成

验证码的"取出即删"是全项目最典型的多步原子性场景，原来写法有并发漏洞，现在已全部改为 Lua 原子执行。

### 改造前（CaptchaService / SmsService / EmailService）

```java
String saved = redisTemplate.opsForValue().get(key);   // 第 1 步
if (saved != null) {
    redisTemplate.delete(key);                          // 第 2 步
}
// 问题：并发下两个请求可能同时通过第 1 步，同一个验证码被用两次
```

### 改造后

```java
String saved = redisAtomicService.takeOnce(key);   // Lua 脚本内 GET+DEL 一次完成
// 键不存在返回 null，存在则返回值并原子删除
```

---

## 四、演示接口速查（答辩直接用）

基础路径：`/api/redis/atomic`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/init?stock=100` | 初始化演示库存 |
| GET  | `/stock` | 查看当前库存 |
| POST | `/deduct?strategy=naive\|watch\|lua\|lock&qty=1` | 单次扣减，四种策略任选 |
| POST | `/benchmark?stock=20&threads=100&qty=1` | 三轮并发压测对比 |
| GET  | `/watch-demo` | WATCH 冲突演示（事务放弃执行） |

Swagger UI：`http://localhost:8080/swagger-ui.html`，找 **Redis 原子性演示** 标签。

---

## 五、运行方式

### 前置条件

1. **Redis 启动**：本机 6379 端口（应用启动时 Redisson 会立即建连，Redis 没起来会启动失败）。
2. **JDK 17**（pom.xml 的 compiler release 为 17）。

### 启动 / 构建

```bash
cd AiJobAgent-Backend
JAVA_HOME=$(/usr/libexec/java_home -v 17) mvn spring-boot:run
JAVA_HOME=$(/usr/libexec/java_home -v 17) mvn -s settings.xml clean compile
```

---

## 六、编译验证记录

- JDK：17.0.14（JBR）
- Maven：3.9.9
- 结果：**BUILD SUCCESS**（83 个源文件编译通过，0 error）

---

## 七、改动文件清单（绝对路径）

**新增**：
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/config/RedissonConfig.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/redis/service/RedisAtomicService.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/redis/controller/RedisAtomicDemoController.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/redis/dto/DeductResult.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/resources/lua/take_once.lua`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/resources/lua/stock_deduct.lua`

**修改**：
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/pom.xml`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/auth/service/CaptchaService.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/auth/service/SmsService.java`
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/src/main/java/com/campus/jobagent/modules/auth/service/EmailService.java`

**本文件**：
- `/Users/zyl/Desktop/软件工程/11.19AiJobAgent-Backend/AiJobAgent-Backend/REDIS_ATOMIC_CHANGELOG.md`
