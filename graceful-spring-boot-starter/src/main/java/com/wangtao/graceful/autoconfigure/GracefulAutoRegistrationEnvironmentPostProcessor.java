package com.wangtao.graceful.autoconfigure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * 以最低优先级将官方自动注册开关置为 false, 避免服务过早注册.
 * 业务应用显式配置为 true 时以显式配置为准, 此时本 starter 自动退避.
 *
 * @author wangtao
 */
public class GracefulAutoRegistrationEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String AUTO_REGISTRATION_ENABLED = "spring.cloud.service-registry.auto-registration.enabled";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getProperty(AUTO_REGISTRATION_ENABLED) != null) {
            return;
        }
        Map<String, Object> defaults = new HashMap<>();
        defaults.put(AUTO_REGISTRATION_ENABLED, "false");
        environment.getPropertySources().addLast(
                new MapPropertySource("gracefulRegistrationDefault", defaults));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
