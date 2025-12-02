package com.orin.middleware.dynamic.thread.pool.sdk.domain;


import com.orin.middleware.dynamic.thread.pool.sdk.domain.model.entity.ThreadPoolConfigEntity;

import java.util.List;

/**
 * @author orin
 * @description 动态线程池服务
 */
public interface IDynamicThreadPoolService {

    /**
     * 查询线程池列表
     *
     * @return
     */
    List<ThreadPoolConfigEntity> queryThreadPoolList();

    /**
     * 根据名字查询线程池
     *
     * @param threadPoolName
     * @return
     */
    ThreadPoolConfigEntity queryThreadPoolConfigByName(String threadPoolName);

    /**
     * 修改线程池配置
     *
     * @param threadPoolConfigEntity
     */
    void updateThreadPoolConfig(ThreadPoolConfigEntity threadPoolConfigEntity);

}
