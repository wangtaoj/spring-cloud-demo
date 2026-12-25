package com.wangtao.graceful.registration;

import com.alibaba.cloud.nacos.NacosDiscoveryProperties;
import com.alibaba.cloud.nacos.registry.NacosRegistration;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistry;
import com.wangtao.graceful.autoconfigure.GracefulShutdownProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.ConfigurableWebServerApplicationContext;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GracefulRegistrationCoordinatorTest {

    private NacosServiceRegistry serviceRegistry;

    private NacosRegistration registration;

    private NacosDiscoveryProperties discoveryProperties;

    private GracefulShutdownProperties properties;

    private GracefulRegistrationCoordinator coordinator;

    private final AtomicInteger port = new AtomicInteger(-1);

    @BeforeEach
    void setUp() {
        serviceRegistry = mock(NacosServiceRegistry.class);
        registration = mock(NacosRegistration.class);
        discoveryProperties = mock(NacosDiscoveryProperties.class);
        Environment environment = mock(Environment.class);

        when(environment.getProperty("server.shutdown")).thenReturn("graceful");
        when(discoveryProperties.isRegisterEnabled()).thenReturn(true);
        when(registration.getHost()).thenReturn("127.0.0.1");
        when(registration.getPort()).thenAnswer(invocation -> port.get());
        doAnswer(invocation -> {
            port.set(invocation.getArgument(0));
            return null;
        }).when(registration).setPort(anyInt());

        properties = new GracefulShutdownProperties();
        properties.setDrainWait(Duration.ZERO);

        coordinator = new GracefulRegistrationCoordinator(serviceRegistry, registration,
                discoveryProperties, properties, environment);
    }

    @Test
    void shouldRegisterOnlyAfterApplicationReady() {
        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));

        verify(registration).setPort(8080);
        verify(serviceRegistry, never()).register(any());
        verify(serviceRegistry, never()).deregister(any());

        coordinator.onApplicationReady(applicationReadyEvent());

        verify(serviceRegistry).register(registration);
    }

    @Test
    void shouldDeregisterAndWaitBeforeWebServerStops() {
        properties.setDrainWait(Duration.ofMillis(100));
        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));
        coordinator.onApplicationReady(applicationReadyEvent());

        long start = System.nanoTime();
        coordinator.stop();
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - start).toMillis();

        verify(serviceRegistry).deregister(registration);
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(80);
        assertThat(coordinator.isRunning()).isFalse();
    }

    @Test
    void shouldBeIdempotentForConcurrentStop() {
        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));
        coordinator.onApplicationReady(applicationReadyEvent());

        coordinator.stop();
        coordinator.stop();

        verify(serviceRegistry, times(1)).deregister(registration);
    }

    @Test
    void shouldStopWaitingWhenInterrupted() {
        properties.setDrainWait(Duration.ofSeconds(10));
        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));
        coordinator.onApplicationReady(applicationReadyEvent());

        Thread.currentThread().interrupt();
        long start = System.nanoTime();
        coordinator.stop();
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(elapsedMillis).isLessThan(1000);
        assertThat(Thread.interrupted()).isTrue();
    }

    @Test
    void shouldIgnoreManagementWebServerEvent() {
        coordinator.start();
        WebServerInitializedEvent event = webServerInitializedEvent(8082);
        ConfigurableWebServerApplicationContext managementContext = managementContext();
        when(event.getApplicationContext()).thenReturn(managementContext);

        coordinator.onWebServerInitialized(event);

        verify(registration, never()).setPort(anyInt());
    }

    @Test
    void shouldIgnoreManagementApplicationReadyEvent() {
        coordinator.start();
        ApplicationReadyEvent event = new ApplicationReadyEvent(mock(SpringApplication.class),
                new String[0], managementContext(), Duration.ZERO);

        coordinator.onApplicationReady(event);

        verifyNoInteractions(serviceRegistry);
    }

    @Test
    void shouldSkipRegistrationWhenRegisterDisabled() {
        when(discoveryProperties.isRegisterEnabled()).thenReturn(false);
        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));
        coordinator.onApplicationReady(applicationReadyEvent());
        coordinator.stop();

        verifyNoInteractions(serviceRegistry);
    }

    @Test
    void shouldFailStartupWhenRegisterFails() {
        doThrow(new RuntimeException("register failed")).when(serviceRegistry).register(registration);

        coordinator.start();
        coordinator.onWebServerInitialized(webServerInitializedEvent(8080));

        assertThatThrownBy(() -> coordinator.onApplicationReady(applicationReadyEvent()))
                .isInstanceOf(RuntimeException.class);
        verify(serviceRegistry, times(1)).register(registration);

        coordinator.stop();
        verify(serviceRegistry, never()).deregister(registration);
    }

    private WebServerInitializedEvent webServerInitializedEvent(int port) {
        WebServer webServer = mock(WebServer.class);
        when(webServer.getPort()).thenReturn(port);
        WebServerInitializedEvent event = mock(WebServerInitializedEvent.class);
        when(event.getWebServer()).thenReturn(webServer);
        when(event.getApplicationContext()).thenReturn(null);
        return event;
    }

    private ConfigurableWebServerApplicationContext managementContext() {
        ConfigurableWebServerApplicationContext context = mock(ConfigurableWebServerApplicationContext.class);
        when(context.getServerNamespace()).thenReturn("management");
        return context;
    }

    private ApplicationReadyEvent applicationReadyEvent() {
        return new ApplicationReadyEvent(mock(SpringApplication.class), new String[0],
                mock(ConfigurableApplicationContext.class), Duration.ZERO);
    }
}
