package com.campushub.order.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on @Scheduled jobs (the order expiry scan).
 * Tests set campushub.order.expiry-job-enabled=false and call the job directly,
 * so a background thread never changes data in the middle of a test.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "campushub.order.expiry-job-enabled", havingValue = "true", matchIfMissing = true)
public class OrderSchedulingConfiguration {
}
