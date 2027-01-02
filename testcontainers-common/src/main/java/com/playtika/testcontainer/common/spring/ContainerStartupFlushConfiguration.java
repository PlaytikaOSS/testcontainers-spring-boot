package com.playtika.testcontainer.common.spring;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.testcontainers.containers.GenericContainer;

/**
 * Safety net for scheduled container starts: forces creation of every
 * {@link GenericContainer} bean and flushes {@link ContainerStartupCoordinator}, so that
 * containers which nothing else eagerly initialized (e.g. {@code @Lazy} beans, or modules
 * without a {@code *DependenciesAutoConfiguration}) are still started before the context
 * finishes refreshing. The primary flush trigger is
 * {@link EmbeddedContainersLifecycleBeanPostProcessor}; {@code flush()} is idempotent, so
 * this bean is a no-op in the common case.
 */
@AutoConfiguration
@AutoConfigureOrder(value = Ordered.LOWEST_PRECEDENCE)
@ConditionalOnProperty(prefix = "embedded.containers", name = "enabled", matchIfMissing = true)
public class ContainerStartupFlushConfiguration {

    @Bean
    public ContainerStartupFlushTrigger containerStartupFlushTrigger(
            ContainerStartupCoordinator startupCoordinator,
            @Autowired(required = false) GenericContainer[] allContainers) {
        startupCoordinator.flush();
        return new ContainerStartupFlushTrigger();
    }

    public static class ContainerStartupFlushTrigger {
    }
}
