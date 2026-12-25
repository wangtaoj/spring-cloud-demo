package com.wangtao.graceful.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 优雅注册/注销配置
 *
 * @author wangtao
 */
@ConfigurationProperties(prefix = "graceful.shutdown")
public class GracefulShutdownProperties {

    /**
     * 从注册中心注销后保持服务的时间, 用于等待调用方感知实例下线.
     * 需覆盖调用方 LoadBalancer 实例缓存 TTL, 并与 K8s terminationGracePeriodSeconds 协调.
     */
    private Duration drainWait = Duration.ofSeconds(40);

    public Duration getDrainWait() {
        return drainWait;
    }

    public void setDrainWait(Duration drainWait) {
        this.drainWait = drainWait;
    }
}
