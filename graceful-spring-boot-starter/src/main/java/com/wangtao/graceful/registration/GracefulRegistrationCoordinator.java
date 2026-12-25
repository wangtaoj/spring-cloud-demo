package com.wangtao.graceful.registration;

import com.alibaba.cloud.nacos.NacosDiscoveryProperties;
import com.alibaba.cloud.nacos.registry.NacosRegistration;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistry;
import com.wangtao.graceful.autoconfigure.GracefulShutdownProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.ConfigurableWebServerApplicationContext;
import org.springframework.boot.web.context.WebServerGracefulShutdownLifecycle;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 接管 Nacos 注册/注销时机:
 * 1. 启动时等 ApplicationReadyEvent(所有 ApplicationRunner 执行完)后再注册;
 * 2. 停机时在 Web 容器停止前先注销并等待调用方感知, 之后再由 Web 容器优雅停机和排空在途请求.
 *
 * @author wangtao
 */
public class GracefulRegistrationCoordinator implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(GracefulRegistrationCoordinator.class);

    /**
     * 比 Web 容器优雅停机高 100, 保证关闭时先注销和等待, 再停止 Web 容器
     */
    public static final int PHASE = WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE + 100;

    private final NacosServiceRegistry serviceRegistry;

    private final NacosRegistration registration;

    private final NacosDiscoveryProperties discoveryProperties;

    private final GracefulShutdownProperties properties;

    private final Environment environment;

    private final AtomicReference<State> state = new AtomicReference<>(State.NEW);

    private final AtomicBoolean running = new AtomicBoolean(false);

    public GracefulRegistrationCoordinator(NacosServiceRegistry serviceRegistry,
                                           NacosRegistration registration,
                                           NacosDiscoveryProperties discoveryProperties,
                                           GracefulShutdownProperties properties,
                                           Environment environment) {
        this.serviceRegistry = serviceRegistry;
        this.registration = registration;
        this.discoveryProperties = discoveryProperties;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void start() {
        if (state.compareAndSet(State.NEW, State.ARMED)) {
            running.set(true);
            warnIfNotGracefulShutdown();
        }
    }

    @Override
    public void stop() {
        synchronized (this) {
            State current = state.get();
            if (current != State.REGISTERED) {
                state.set(State.STOPPED);
                running.set(false);
                return;
            }
            state.set(State.DRAINING);
            try {
                // Boot 在 doClose 中已发布 REFUSING_TRAFFIC, 这里注销实例后等待调用方感知
                serviceRegistry.deregister(registration);
                waitForDrain();
            } finally {
                state.set(State.STOPPED);
                running.set(false);
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return PHASE;
    }

    /**
     * 只记录端口, 此时不注册
     */
    @EventListener
    public void onWebServerInitialized(WebServerInitializedEvent event) {
        if (isManagementContext(event.getApplicationContext())) {
            return;
        }
        if (registration.getPort() <= 0) {
            registration.setPort(event.getWebServer().getPort());
        }
    }

    /**
     * 所有 ApplicationRunner 执行完成后才注册; 事件返回后 Boot 才将 readiness 置为 ACCEPTING_TRAFFIC
     */
    @EventListener
    public void onApplicationReady(ApplicationReadyEvent event) {
        if (isManagementContext(event.getApplicationContext())) {
            return;
        }
        if (!discoveryProperties.isRegisterEnabled()) {
            log.info("Nacos 注册已禁用, 跳过注册");
            return;
        }
        if (registration.getPort() <= 0) {
            throw new IllegalStateException("尚未获取到 Web 服务端口, 无法注册到 Nacos");
        }
        serviceRegistry.register(registration);
        state.set(State.REGISTERED);
        log.info("服务已注册到 Nacos: {}:{}", registration.getHost(), registration.getPort());
    }

    /**
     * 保持服务可用等待调用方缓存过期, 期间不拒绝请求
     */
    private void waitForDrain() {
        Duration drainWait = properties.getDrainWait();
        if (drainWait == null || drainWait.isNegative() || drainWait.isZero()) {
            return;
        }
        log.info("等待 {} 让调用方感知实例下线, 期间继续处理请求", drainWait);
        try {
            Thread.sleep(drainWait.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("等待调用方感知下线被中断, 立即进入优雅停机");
        }
    }

    private boolean isManagementContext(ApplicationContext context) {
        return context instanceof ConfigurableWebServerApplicationContext webServerContext
                && "management".equals(webServerContext.getServerNamespace());
    }

    private void warnIfNotGracefulShutdown() {
        String shutdown = environment.getProperty("server.shutdown");
        if (!"graceful".equalsIgnoreCase(shutdown)) {
            log.warn("未开启 server.shutdown=graceful, 停机时在途请求可能不会被排空");
        }
    }

    private enum State {
        NEW,
        ARMED,
        REGISTERED,
        DRAINING,
        STOPPED
    }
}
