package com.campushub.order.config;

import com.campushub.order.repository.OrderRepository;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration(proxyBeanMethods = false)
@EntityScan(basePackages = "com.campushub.order.domain")
@EnableJpaRepositories(basePackageClasses =  OrderRepository.class)
public class OrderModuleConfiguration {
}
