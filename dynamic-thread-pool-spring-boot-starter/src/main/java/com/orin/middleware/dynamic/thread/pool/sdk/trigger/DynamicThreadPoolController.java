package com.orin.middleware.dynamic.thread.pool.sdk.trigger;

import com.alibaba.fastjson.JSON;
import com.orin.middleware.dynamic.thread.pool.sdk.domain.IDynamicThreadPoolService;
import com.orin.middleware.dynamic.thread.pool.sdk.domain.model.entity.ThreadPoolConfigEntity;
import com.orin.middleware.dynamic.thread.pool.sdk.domain.model.valobj.RegistryEnumVO;
import com.orin.middleware.dynamic.thread.pool.types.Response;
import org.redisson.api.RList;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import java.util.List;

@RestController()
@CrossOrigin("*")
@RequestMapping("/api/v1/dynamic/thread/pool/")
public class DynamicThreadPoolController {

    private final Logger logger = LoggerFactory.getLogger(DynamicThreadPoolController.class);

    @Resource
    private RedissonClient dynamicThreadRedissonClient;

    @Resource
    private IDynamicThreadPoolService dynamicThreadPoolService;

    @RequestMapping(value = "query_thread_pool_list", method = RequestMethod.GET)
    public Response<List<ThreadPoolConfigEntity>> queryThreadPoolList() {
        try {
            RList<ThreadPoolConfigEntity> cacheList = dynamicThreadRedissonClient.getList(RegistryEnumVO.THREAD_POOL_CONFIG_LIST_KEY.getKey());
            return new Response<>(Response.Code.SUCCESS.getCode(), Response.Code.SUCCESS.getInfo(), cacheList.readAll());
        } catch (Exception e) {
            logger.error("查询线程池数据异常", e);
            return new Response<>(Response.Code.UN_ERROR.getCode(), Response.Code.UN_ERROR.getInfo(), null);
        }
    }

    @RequestMapping(value = "query_thread_pool_config", method = RequestMethod.GET)
    public Response<ThreadPoolConfigEntity> queryThreadPoolConfig(@RequestParam String appName, @RequestParam String threadPoolName) {
        try {
            String cacheKey = RegistryEnumVO.THREAD_POOL_CONFIG_PARAMETER_LIST_KEY.getKey() + "_" + appName + "_" + threadPoolName;
            ThreadPoolConfigEntity threadPoolConfigEntity = dynamicThreadRedissonClient.<ThreadPoolConfigEntity>getBucket(cacheKey).get();
            if (threadPoolConfigEntity == null) {
                threadPoolConfigEntity = dynamicThreadPoolService.queryThreadPoolConfigByName(threadPoolName);
            }
            return new Response<>(Response.Code.SUCCESS.getCode(), Response.Code.SUCCESS.getInfo(), threadPoolConfigEntity);
        } catch (Exception e) {
            logger.error("查询线程池配置异常", e);
            return new Response<>(Response.Code.UN_ERROR.getCode(), Response.Code.UN_ERROR.getInfo(), null);
        }
    }

    @RequestMapping(value = "update_thread_pool_config", method = RequestMethod.POST)
    public Response<Boolean> updateThreadPoolConfig(@RequestBody ThreadPoolConfigEntity request) {
        try {
            logger.info("修改线程池配置开始 {} {} {}", request.getAppName(), request.getThreadPoolName(), JSON.toJSONString(request));
            RTopic topic = dynamicThreadRedissonClient.getTopic(RegistryEnumVO.DYNAMIC_THREAD_POOL_REDIS_TOPIC.getKey() + "_" + request.getAppName());
            topic.publish(request);
            logger.info("修改线程池配置完成 {} {}", request.getAppName(), request.getThreadPoolName());
            return new Response<>(Response.Code.SUCCESS.getCode(), Response.Code.SUCCESS.getInfo(), true);
        } catch (Exception e) {
            logger.error("修改线程池配置异常 {}", JSON.toJSONString(request), e);
            return new Response<>(Response.Code.UN_ERROR.getCode(), Response.Code.UN_ERROR.getInfo(), false);
        }
    }
}
