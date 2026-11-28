package com.campus.jobagent.modules.redis.service;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.redis.dto.DeductResult;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Redis 原子性演示服务：把"单命令 / 事务 / Lua / 分布式锁"四种手段放在同一份代码里对照。
 *
 * <p>业务背景统一用"库存扣减"：必须做到"判断库存 + 扣减"之间不被其他请求插入，否则超卖。
 *
 * <p>四种手段：
 * <ul>
 *   <li>① 单命令：{@code SET k v EX}、{@code DECRBY}、{@code DEL} 由 Redis 单线程串行执行，天然原子；
 *       但"先 GET 再 SET"是两条命令，中间会产生竞态，所以只适合单步操作。</li>
 *   <li>② 事务 WATCH + MULTI/EXEC：乐观锁。WATCH 的键在 EXEC 前被改动则整个事务放弃执行（返回 null）；
 *       注意 Redis 事务没有回滚，命令运行时出错只会让该条失败，已执行的命令不会撤销。</li>
 *   <li>③ Lua 脚本：EVAL 执行期间 Redis 不会插入其他命令，判断 + 扣减写在一段脚本里，是原子的。</li>
 *   <li>④ Redisson 分布式锁：用 Redis 的原子指令（SET NX PX + Lua 续期/释放）实现并发互斥，
 *       把"判断 + 扣减"包在锁内，适合跨服务、跨 JVM 的临界区。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class RedisAtomicService {

    /** 演示用库存键 */
    public static final String DEMO_STOCK_KEY = RedisKeys.PREFIX + "demo:stock";

    /** 演示用库存锁键 */
    private static final String DEMO_STOCK_LOCK_KEY = RedisKeys.PREFIX + "lock:demo:stock";

    /** 乐观锁最大重试次数 */
    private static final int WATCH_MAX_RETRY = 20;

    /** 取不到镜像值时的内部标记 */
    private static final int WATCH_CONFLICT = -3;

    private static final DefaultRedisScript<String> TAKE_ONCE_SCRIPT = new DefaultRedisScript<>();

    private static final DefaultRedisScript<Long> STOCK_DEDUCT_SCRIPT = new DefaultRedisScript<>();

    static {
        TAKE_ONCE_SCRIPT.setLocation(new ClassPathResource("lua/take_once.lua"));
        TAKE_ONCE_SCRIPT.setResultType(String.class);
        STOCK_DEDUCT_SCRIPT.setLocation(new ClassPathResource("lua/stock_deduct.lua"));
        STOCK_DEDUCT_SCRIPT.setResultType(Long.class);
    }

    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;

    /**
     * ③ Lua：一次性消费（GET + DEL 原子执行）。
     *
     * <p>替代原先的 "get 再 delete" 两步写法；两步写法在并发下同一个值可能被两个请求同时读到，
     * 验证码就会被重复使用。脚本在 Redis 内部执行期间不会被其他命令插入。
     *
     * @return 被消费的值，键不存在或已被消费返回 null
     */
    public String takeOnce(String key) {
        return redisTemplate.execute(TAKE_ONCE_SCRIPT, List.of(key));
    }

    /** 初始化演示库存。 */
    public void initStock(int stock) {
        redisTemplate.opsForValue().set(DEMO_STOCK_KEY, String.valueOf(stock));
    }

    /** 当前演示库存，键不存在返回 null。 */
    public Integer currentStock() {
        String raw = redisTemplate.opsForValue().get(DEMO_STOCK_KEY);
        return raw == null ? null : Integer.valueOf(raw);
    }

    /**
     * 反例：先 GET 再 DECRBY，两条命令之间留出业务耗时，并发下必然超卖。
     * 用来和下面三种方案做对比。
     */
    public DeductResult deductWithoutAtomic(int qty) {
        String raw = redisTemplate.opsForValue().get(DEMO_STOCK_KEY);
        if (raw == null) {
            return DeductResult.fail("库存键不存在");
        }
        int stock = Integer.parseInt(raw);
        if (stock < qty) {
            return DeductResult.fail("库存不足");
        }
        try {
            // 模拟"查库存 -> 校验 -> 扣减"之间的业务耗时，放大竞态窗口
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return DeductResult.fail("线程被中断");
        }
        redisTemplate.opsForValue().decrement(DEMO_STOCK_KEY, qty);
        return DeductResult.ok(stock - qty, 1);
    }

    /**
     * ③ Lua：判断库存与扣减写在同一个脚本里，一次 EVAL 完成。
     */
    public DeductResult deductByLua(int qty) {
        Long result = redisTemplate.execute(STOCK_DEDUCT_SCRIPT, List.of(DEMO_STOCK_KEY), String.valueOf(qty));
        if (result == null) {
            return DeductResult.fail("脚本没有返回值");
        }
        if (result == -2L) {
            return DeductResult.fail("库存键不存在");
        }
        if (result == -1L) {
            return DeductResult.fail("库存不足");
        }
        return DeductResult.ok(result.intValue(), 1);
    }

    /**
     * ② WATCH + MULTI/EXEC 乐观锁：读库存后 MULTI 排队扣减，EXEC 时若发现键被改过就整体放弃并重试。
     *
     * <p>这里必须是"读 - 判断 - 写"在一个连接里完成，所以用 {@link SessionCallback} 绑定同一条连接。
     */
    public DeductResult deductByWatch(int qty) {
        for (int attempt = 1; attempt <= WATCH_MAX_RETRY; attempt++) {
            Integer result = redisTemplate.execute(new SessionCallback<Integer>() {
                @Override
                @SuppressWarnings({"unchecked", "rawtypes"})
                public Integer execute(RedisOperations operations) {
                    operations.watch(DEMO_STOCK_KEY);
                    String raw = (String) operations.opsForValue().get(DEMO_STOCK_KEY);
                    if (raw == null) {
                        operations.unwatch();
                        return -2;
                    }
                    int stock = Integer.parseInt(raw);
                    if (stock < qty) {
                        operations.unwatch();
                        return -1;
                    }
                    operations.multi();
                    operations.opsForValue().decrement(DEMO_STOCK_KEY, qty);
                    List<?> execResult = operations.exec();
                    // exec 返回 null / 空列表 = WATCH 的键被改动，事务被放弃（不是回滚，是根本没执行）
                    return execResult == null || execResult.isEmpty() ? WATCH_CONFLICT : stock - qty;
                }
            });

            if (result == null) {
                return DeductResult.fail("事务执行异常");
            }
            if (result == -2) {
                return DeductResult.fail("库存键不存在");
            }
            if (result == -1) {
                return DeductResult.fail("库存不足");
            }
            if (result != WATCH_CONFLICT) {
                return DeductResult.ok(result, attempt);
            }
        }
        return DeductResult.fail("乐观锁冲突超过 " + WATCH_MAX_RETRY + " 次，放弃扣减");
    }

    /**
     * ④ Redisson 分布式锁：互斥执行"判断 + 扣减"，跨线程/跨 JVM 都有效。
     */
    public DeductResult deductByLock(int qty) {
        RLock lock = redissonClient.getLock(DEMO_STOCK_LOCK_KEY);
        boolean locked = false;
        try {
            // 最多等 1 秒拿锁，拿到后 3 秒自动释放（看门狗续期在指定 leaseTime 后不再生效）
            locked = lock.tryLock(1, 3, TimeUnit.SECONDS);
            if (!locked) {
                return DeductResult.fail("获取分布式锁超时");
            }
            String raw = redisTemplate.opsForValue().get(DEMO_STOCK_KEY);
            if (raw == null) {
                return DeductResult.fail("库存键不存在");
            }
            int stock = Integer.parseInt(raw);
            if (stock < qty) {
                return DeductResult.fail("库存不足");
            }
            redisTemplate.opsForValue().decrement(DEMO_STOCK_KEY, qty);
            return DeductResult.ok(stock - qty, 1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return DeductResult.fail("等待锁被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * ② 演示 WATCH 的"放弃执行"：写事务之前模拟另一个客户端改了同一个键，
     * 结果 EXEC 直接返回 null，扣减没有生效。
     */
    public Map<String, Object> watchAbortDemo() {
        redisTemplate.opsForValue().set(DEMO_STOCK_KEY, "100");
        Map<String, Object> result = new LinkedHashMap<>();

        redisTemplate.execute(new SessionCallback<Void>() {
            @Override
            @SuppressWarnings({"unchecked", "rawtypes"})
            public Void execute(RedisOperations operations) {
                operations.watch(DEMO_STOCK_KEY);
                result.put("WATCH时的库存", operations.opsForValue().get(DEMO_STOCK_KEY));

                // 模拟另一个客户端在本事务提交前写入同一个键（WATCH 会对本连接的修改同样敏感）
                operations.opsForValue().set(DEMO_STOCK_KEY, "999");
                result.put("模拟其他客户端写入", "999");

                operations.multi();
                operations.opsForValue().decrement(DEMO_STOCK_KEY, 1);
                List<?> execResult = operations.exec();
                result.put("EXEC返回值", execResult == null || execResult.isEmpty()
                        ? "null / 空（事务被放弃）"
                        : execResult);
                return null;
            }
        });

        result.put("最终库存", redisTemplate.opsForValue().get(DEMO_STOCK_KEY));
        result.put("结论", "WATCH 的键在 EXEC 前被改动，整个事务不执行：扣减没有生效，库存仍是最新写入的 999");
        return result;
    }

    /**
     * 并发对比：同一初始库存下，分别用 反例 / Lua / Redisson 锁 各跑一轮并发扣减。
     *
     * <p>WATCH 依赖连接级状态（WATCH 与 MULTI 必须同一条连接），不适合"单连接多线程"压测，
     * 单独用 {@code /deduct?strategy=watch} 做单次验证。
     */
    public Map<String, Object> benchmark(int stock, int threads, int qty) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("初始库存", stock);
        data.put("并发线程数", threads);
        data.put("每次扣减", qty);
        data.put("无原子控制（反例）", runConcurrently(stock, threads, qty, this::deductWithoutAtomic));
        data.put("Lua 脚本", runConcurrently(stock, threads, qty, this::deductByLua));
        data.put("Redisson 分布式锁", runConcurrently(stock, threads, qty, this::deductByLock));
        data.put("说明", "「实际扣减」大于初始库存或出现负库存即为超卖；WATCH 需多线程压测时请改用独立连接池");
        return data;
    }

    /** 用 countDownLatch 让所有线程同时起跑，统计成功/失败与最终库存。 */
    private Map<String, Object> runConcurrently(int stock, int threads, int qty, Function<Integer, DeductResult> action) {
        initStock(stock);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        startGate.await();
                        if (action.apply(qty).success()) {
                            success.incrementAndGet();
                        } else {
                            failed.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            startGate.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        Integer remaining = currentStock();
        int deducted = stock - (remaining == null ? 0 : remaining);
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("成功次数", success.get());
        stat.put("失败次数", failed.get());
        stat.put("剩余库存", remaining);
        stat.put("实际扣减", deducted);
        stat.put("是否超卖", deducted > stock || (remaining != null && remaining < 0));
        return stat;
    }
}
