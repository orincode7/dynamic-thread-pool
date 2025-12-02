# 动态线程池

## 为什么需要动态线程池

- **流量波动大**：静态线程池在高峰可能顶不住，低谷则资源浪费。
- **在线可调**：动态线程池可在不重启的前提下调整核心/最大线程数、队列容量、存活时间、拒绝策略等。

## 总体思路

1. 定时上报线程池指标到 Redis（可选），前端控制台展示。
2. 通过接口修改配置，Redis Topic 广播到各实例，监听后立即生效，再上报最新状态以供校验和展示。

------

## 最小使用示例

### 定义线程池

```java
@Bean("threadPoolExecutor01")
public ThreadPoolExecutor threadPoolExecutor01(ThreadPoolConfigProperties properties) {
    RejectedExecutionHandler handler = new ThreadPoolExecutor.CallerRunsPolicy();
    return new ThreadPoolExecutor(
            properties.getCorePoolSize(),
            properties.getMaxPoolSize(),
            properties.getKeepAliveTime(),
            TimeUnit.SECONDS,
            new DynamicLinkedBlockingQueue<>(properties.getBlockQueueSize()),
            Executors.defaultThreadFactory(),
            handler
    );
}
```

### 持续提交任务观察效果

```java
threadPoolExecutor01.submit(() -> {
    try {
        int initialDelay = new Random().nextInt(10) + 1;
        int sleepTime = new Random().nextInt(10) + 1;
        TimeUnit.SECONDS.sleep(initialDelay);
        TimeUnit.SECONDS.sleep(sleepTime);
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
    }
});
```

### 示例配置

```yml
thread:
  pool:
    executor:
      config:
        core-pool-size: 20
        max-pool-size: 50
        keep-alive-time: 5000
        block-queue-size: 5000
        policy: CallerRunsPolicy

dynamic:
  thread:
    pool:
      config:
        enabled: true
        host: 127.0.0.1
        port: 6379
```

------

## 可扩缩容队列实现

自定义队列 `DynamicLinkedBlockingQueue` 支持运行时调整容量：

```java
public void setCapacity(int newCapacity) {
    if (newCapacity <= 0) throw new IllegalArgumentException();
    putLock.lock();
    try {
        this.capacity = newCapacity;
        notFull.signalAll();
    } finally {
        putLock.unlock();
    }
}
```

**关键点**：缩容不丢任务，通过阻塞后续入队来控压。

------

## 在线调参示例

更新线程池配置：

```java
threadPoolExecutor.setCorePoolSize(req.getCorePoolSize());
threadPoolExecutor.setMaximumPoolSize(req.getMaximumPoolSize());
if (req.getKeepAliveTime() > 0) {
    threadPoolExecutor.setKeepAliveTime(req.getKeepAliveTime(), TimeUnit.SECONDS);
}
threadPoolExecutor.allowCoreThreadTimeOut(req.getAllowsCoreThreadTimeOut());

if (req.getRejectedExecutionHandler() != null) {
    RejectedExecutionHandler handler = switch (req.getRejectedExecutionHandler()) {
        case "AbortPolicy" -> new ThreadPoolExecutor.AbortPolicy();
        case "DiscardPolicy" -> new ThreadPoolExecutor.DiscardPolicy();
        case "DiscardOldestPolicy" -> new ThreadPoolExecutor.DiscardOldestPolicy();
        case "CallerRunsPolicy" -> new ThreadPoolExecutor.CallerRunsPolicy();
        default -> threadPoolExecutor.getRejectedExecutionHandler();
    };
    threadPoolExecutor.setRejectedExecutionHandler(handler);
}

if (req.getQueueCapacity() > 0 && threadPoolExecutor.getQueue() instanceof DynamicLinkedBlockingQueue) {
    ((DynamicLinkedBlockingQueue<?>) threadPoolExecutor.getQueue()).setCapacity(req.getQueueCapacity());
}
```

发布到 Redis：

```java
RTopic topic = redisson.getTopic("DYNAMIC_THREAD_POOL_REDIS_TOPIC_" + req.getAppName());
topic.publish(req);
```

应用端监听并回报最新状态：

```java
dynamicThreadPoolService.updateThreadPoolConfig(msg);
List<ThreadPoolConfigEntity> list = dynamicThreadPoolService.queryThreadPoolList();
registry.reportThreadPool(list);
ThreadPoolConfigEntity cur = dynamicThreadPoolService.queryThreadPoolConfigByName(msg.getThreadPoolName());
registry.reportThreadPoolConfigParameter(cur);
```

------

## 前端控制台与接口

- 提供线程池列表、详情、在线修改，支持自动刷新。
- 主要接口：
    - `GET /api/v1/dynamic/thread/pool/query_thread_pool_list`
    - `GET /api/v1/dynamic/thread/pool/query_thread_pool_config?appName={app}&threadPoolName={pool}`
    - `POST /api/v1/dynamic/thread/pool/update_thread_pool_config`

示例请求：

```
curl 'http://localhost:8093/api/v1/dynamic/thread/pool/query_thread_pool_list'

curl 'http://localhost:8093/api/v1/dynamic/thread/pool/query_thread_pool_config?appName=dynamic-thread-pool-test-app&threadPoolName=threadPoolExecutor01'

curl -X POST 'http://localhost:8093/api/v1/dynamic/thread/pool/update_thread_pool_config' \
  -H 'Content-Type: application/json' \
  -d '{
    "appName": "dynamic-thread-pool-test-app",
    "threadPoolName": "threadPoolExecutor01",
    "corePoolSize": 30,
    "maximumPoolSize": 200,
    "keepAliveTime": 20,
    "allowsCoreThreadTimeOut": false,
    "queueCapacity": 8000,
    "rejectedExecutionHandler": "CallerRunsPolicy"
  }'
```

------

## 注意事项

- 队列容量动态调整仅对 `DynamicLinkedBlockingQueue` 生效。
- 缩容后可能出现 `remainingCapacity < 0`，属于设计逻辑，用于限制后续入队压力。
- “上报与监听”可以替换为其他注册中心或消息系统，实现平滑迁移。

------

## 核心线程缩减细节

`ThreadPoolExecutor.setCorePoolSize` 核心逻辑：

1. **增加 corePoolSize** → 尝试立即创建新核心线程。
2. **减少 corePoolSize** → 调用 `interruptIdleWorkers()` 中断空闲线程。

未空闲线程完成当前任务后，`getTask()` 判断 `workerCount > corePoolSize` 会让多余线程在任务结束后退出：

```java
boolean timed = allowCoreThreadTimeOut || wc > corePoolSize;
Runnable r = timed ? workQueue.poll(keepAliveTime) : workQueue.take();
```

重点：

- 空闲线程立即退出。
- 忙线程在完成当前任务后检查线程池状态再退出。
- 缩减影响在任务执行完成后生效，确保线程安全与任务完整性。

------

## 为什么自定义队列

`LinkedBlockingQueue` 的容量是 `final`，无法动态修改：

```java
public class LinkedBlockingQueue<E> extends AbstractQueue<E>
        implements BlockingQueue<E>, java.io.Serializable {
      private final int capacity;
}
```

自定义 `DynamicLinkedBlockingQueue` 支持容量缩减和控压，满足动态线程池需求。