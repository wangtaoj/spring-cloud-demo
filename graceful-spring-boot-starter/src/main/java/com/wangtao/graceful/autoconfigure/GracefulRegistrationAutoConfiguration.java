package com.wangtao.graceful.autoconfigure;

import com.alibaba.cloud.nacos.ConditionalOnNacosDiscoveryEnabled;
import com.alibaba.cloud.nacos.NacosDiscoveryProperties;
import com.alibaba.cloud.nacos.NacosServiceManager;
import com.alibaba.cloud.nacos.registry.NacosRegistration;
import com.alibaba.cloud.nacos.registry.NacosRegistrationCustomizer;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistry;
import com.wangtao.graceful.registration.GracefulRegistrationCoordinator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.List;

/**
 * 关闭官方自动注册装配后, 由本配置声明注册所需 bean 并接管注册/注销时机
 *
 * @author wangtao
 */
@AutoConfiguration(afterName = "com.alibaba.cloud.nacos.discovery.NacosDiscoveryAutoConfiguration")
@ConditionalOnClass({NacosServiceRegistry.class, NacosDiscoveryProperties.class})
@ConditionalOnNacosDiscoveryEnabled
@ConditionalOnProperty(name = "spring.cloud.service-registry.auto-registration.enabled", havingValue = "false")
@EnableConfigurationProperties(GracefulShutdownProperties.class)
public class GracefulRegistrationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public NacosServiceRegistry nacosServiceRegistry(NacosServiceManager nacosServiceManager,
                                                     NacosDiscoveryProperties nacosDiscoveryProperties) {
        return new NacosServiceRegistry(nacosServiceManager, nacosDiscoveryProperties);
    }

    @Bean
    @ConditionalOnMissingBean
    public NacosRegistration nacosRegistration(
            ObjectProvider<List<NacosRegistrationCustomizer>> registrationCustomizers,
            NacosDiscoveryProperties nacosDiscoveryProperties,
            ApplicationContext applicationContext) {
        return new NacosRegistration(registrationCustomizers.getIfAvailable(ArrayList::new),
                nacosDiscoveryProperties, applicationContext);
    }

    @Bean
    @ConditionalOnMissingBean
    public GracefulRegistrationCoordinator gracefulRegistrationCoordinator(
            NacosServiceRegistry nacosServiceRegistry,
            NacosRegistration nacosRegistration,
            NacosDiscoveryProperties nacosDiscoveryProperties,
            GracefulShutdownProperties properties,
            Environment environment) {
        return new GracefulRegistrationCoordinator(nacosServiceRegistry, nacosRegistration,
                nacosDiscoveryProperties, properties, environment);
    }
}
