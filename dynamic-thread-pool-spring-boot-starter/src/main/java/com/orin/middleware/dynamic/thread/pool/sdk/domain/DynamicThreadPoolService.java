package com.orin.middleware.dynamic.thread.pool.sdk.domain;

import com.alibaba.fastjson.JSON;
import com.orin.middleware.dynamic.thread.pool.sdk.domain.model.entity.ThreadPoolConfigEntity;
import com.orin.middleware.dynamic.thread.pool.sdk.queue.DynamicLinkedBlockingQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * @author orin
 * @description:
 */
public class DynamicThreadPoolService implements IDynamicThreadPoolService {

    private final Logger logger = LoggerFactory.getLogger(DynamicThreadPoolService.class);

    private final String applicationName;

    private final Map<String, ThreadPoolExecutor> threadPoolExecutorMap;

    public DynamicThreadPoolService(String applicationName, Map<String, ThreadPoolExecutor> threadPoolExecutorMap) {
        this.applicationName = applicationName;
        this.threadPoolExecutorMap = threadPoolExecutorMap;
    }

    @Override
    public List<ThreadPoolConfigEntity> queryThreadPoolList() {
        Set<String> threadPoolBeanNames = threadPoolExecutorMap.keySet();
        List<ThreadPoolConfigEntity> threadPoolVOList = new ArrayList<>(threadPoolBeanNames.size());
        for (String beanName : threadPoolBeanNames) {
            ThreadPoolExecutor threadPoolExecutor = threadPoolExecutorMap.get(beanName);
            ThreadPoolConfigEntity threadPoolConfigVO = new ThreadPoolConfigEntity(applicationName, beanName);
            threadPoolConfigVO.setCorePoolSize(threadPoolExecutor.getCorePoolSize());
            threadPoolConfigVO.setMaximumPoolSize(threadPoolExecutor.getMaximumPoolSize());
            threadPoolConfigVO.setActiveCount(threadPoolExecutor.getActiveCount());
            threadPoolConfigVO.setPoolSize(threadPoolExecutor.getPoolSize());
            threadPoolConfigVO.setQueueType(threadPoolExecutor.getQueue().getClass().getSimpleName());
            threadPoolConfigVO.setQueueSize(threadPoolExecutor.getQueue().size());
            threadPoolConfigVO.setRemainingCapacity(threadPoolExecutor.getQueue().remainingCapacity());

            if (threadPoolExecutor.getQueue() instanceof DynamicLinkedBlockingQueue<?>) {
                DynamicLinkedBlockingQueue<?> queue = (DynamicLinkedBlockingQueue<?>) threadPoolExecutor.getQueue();
                int capacity = queue.getCapacity();
                threadPoolConfigVO.setQueueCapacity(capacity);
            } else {
                threadPoolConfigVO.setQueueCapacity(threadPoolConfigVO.getQueueSize() + threadPoolConfigVO.getRemainingCapacity());
            }

            threadPoolConfigVO.setKeepAliveTime(threadPoolExecutor.getKeepAliveTime(TimeUnit.SECONDS));
            threadPoolConfigVO.setAllowsCoreThreadTimeOut(threadPoolExecutor.allowsCoreThreadTimeOut());
            threadPoolConfigVO.setRejectedExecutionHandler(threadPoolExecutor.getRejectedExecutionHandler().getClass().getSimpleName());
            threadPoolVOList.add(threadPoolConfigVO);
        }
        return threadPoolVOList;
    }

    @Override
    public ThreadPoolConfigEntity queryThreadPoolConfigByName(String threadPoolName) {
        ThreadPoolExecutor threadPoolExecutor = threadPoolExecutorMap.get(threadPoolName);
        if (null == threadPoolExecutor) {
            return new ThreadPoolConfigEntity(applicationName, threadPoolName);
        }

        // 线程池配置数据
        ThreadPoolConfigEntity threadPoolConfigVO = new ThreadPoolConfigEntity(applicationName, threadPoolName);
        threadPoolConfigVO.setCorePoolSize(threadPoolExecutor.getCorePoolSize());
        threadPoolConfigVO.setMaximumPoolSize(threadPoolExecutor.getMaximumPoolSize());
        threadPoolConfigVO.setActiveCount(threadPoolExecutor.getActiveCount());
        threadPoolConfigVO.setPoolSize(threadPoolExecutor.getPoolSize());
        threadPoolConfigVO.setQueueType(threadPoolExecutor.getQueue().getClass().getSimpleName());
        threadPoolConfigVO.setQueueSize(threadPoolExecutor.getQueue().size());
        threadPoolConfigVO.setRemainingCapacity(threadPoolExecutor.getQueue().remainingCapacity());

        if (threadPoolExecutor.getQueue() instanceof DynamicLinkedBlockingQueue<?>) {
            DynamicLinkedBlockingQueue<?> queue = (DynamicLinkedBlockingQueue<?>) threadPoolExecutor.getQueue();
            int capacity = queue.getCapacity();
            threadPoolConfigVO.setQueueCapacity(capacity);
        } else {
            threadPoolConfigVO.setQueueCapacity(threadPoolConfigVO.getQueueSize() + threadPoolConfigVO.getRemainingCapacity());
        }

        threadPoolConfigVO.setKeepAliveTime(threadPoolExecutor.getKeepAliveTime(TimeUnit.SECONDS));
        threadPoolConfigVO.setAllowsCoreThreadTimeOut(threadPoolExecutor.allowsCoreThreadTimeOut());
        threadPoolConfigVO.setRejectedExecutionHandler(threadPoolExecutor.getRejectedExecutionHandler().getClass().getSimpleName());

        if (logger.isDebugEnabled()) {
            logger.info("动态线程池，配置查询 应用名:{} 线程名:{} 池化配置:{}", applicationName, threadPoolName, JSON.toJSONString(threadPoolConfigVO));
        }

        return threadPoolConfigVO;
    }

    /**
     * 线程池参数动态调整
     *
     * @param threadPoolConfigEntity
     */
    @Override
    public void updateThreadPoolConfig(ThreadPoolConfigEntity threadPoolConfigEntity) {
        if (null == threadPoolConfigEntity || !applicationName.equals(threadPoolConfigEntity.getAppName())) {
            return;
        }
        ThreadPoolExecutor threadPoolExecutor = threadPoolExecutorMap.get(threadPoolConfigEntity.getThreadPoolName());
        if (null == threadPoolExecutor) {
            return;
        }

        threadPoolExecutor.setCorePoolSize(threadPoolConfigEntity.getCorePoolSize());
        threadPoolExecutor.setMaximumPoolSize(threadPoolConfigEntity.getMaximumPoolSize());
        if (threadPoolConfigEntity.getKeepAliveTime() > 0) {
            threadPoolExecutor.setKeepAliveTime(threadPoolConfigEntity.getKeepAliveTime(), TimeUnit.SECONDS);
        }
        threadPoolExecutor.allowCoreThreadTimeOut(threadPoolConfigEntity.getAllowsCoreThreadTimeOut());

        String rejectedExecutionHandler = threadPoolConfigEntity.getRejectedExecutionHandler();
        if (rejectedExecutionHandler != null && rejectedExecutionHandler.length() > 0) {
            RejectedExecutionHandler handler;
            switch (rejectedExecutionHandler) {
                case "AbortPolicy":
                    handler = new ThreadPoolExecutor.AbortPolicy();
                    break;
                case "DiscardPolicy":
                    handler = new ThreadPoolExecutor.DiscardPolicy();
                    break;
                case "DiscardOldestPolicy":
                    handler = new ThreadPoolExecutor.DiscardOldestPolicy();
                    break;
                case "CallerRunsPolicy":
                    handler = new ThreadPoolExecutor.CallerRunsPolicy();
                    break;
                default:
                    handler = threadPoolExecutor.getRejectedExecutionHandler();
                    break;
            }
            threadPoolExecutor.setRejectedExecutionHandler(handler);
        }

        int queueCapacity = threadPoolConfigEntity.getQueueCapacity();
        if (queueCapacity > 0 && threadPoolExecutor.getQueue() instanceof DynamicLinkedBlockingQueue) {
            ((DynamicLinkedBlockingQueue<?>) threadPoolExecutor.getQueue()).setCapacity(queueCapacity);
        }
    }
}
