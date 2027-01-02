package com.playtika.testcontainer.azurite;

import com.playtika.testcontainer.common.utils.ContainerUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.testcontainers.azure.AzuriteContainer;

/**
 * Pre-starts the Azurite container before the application context refreshes, so that
 * {@code embedded.azurite.*} connection properties are present in the environment when
 * Spring Boot evaluates bean conditions during configuration-class processing.
 * <p>
 * This is needed because Spring Cloud Azure's storage auto-configuration resolves
 * {@code spring.cloud.azure.storage.blob.account-name} (typically
 * {@code ${embedded.azurite.account-name}}) while evaluating its bean conditions, before
 * any bean (and therefore before the container bean managed by
 * {@code EmbeddedContainersLifecycleBeanPostProcessor}) exists. In the former Spring
 * Cloud bootstrap setup this worked because the bootstrap context completed before the
 * main context was built.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE}, i.e. after config-data processing has loaded
 * {@code application.*} files. The started container is handed over to
 * {@code EmbeddedAzuriteBootstrapConfiguration#azurite} bean method, which reuses it
 * instead of creating a second one. Skipped when a toxiproxy proxy is enabled for
 * Azurite, because then the container must join the toxiproxy network created as a bean.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
public class EmbeddedAzuriteEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("embedded.containers.enabled", Boolean.class, true)
                || !environment.getProperty("embedded.azurite.enabled", Boolean.class, true)) {
            return;
        }
        if (Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.enabled", Boolean.class))
                || Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.proxies.azurite.enabled", Boolean.class))) {
            log.debug("Skipping Azurite pre-start in EnvironmentPostProcessor: toxiproxy is enabled");
            return;
        }
        AzuriteProperties properties = Binder.get(environment)
                .bind("embedded.azurite", AzuriteProperties.class)
                .orElseGet(AzuriteProperties::new);
        AzuriteContainer container = EmbeddedAzuriteBootstrapConfiguration.createAzuriteContainer(properties, null);
        ContainerUtils.startAndLogTime(container, log);
        EmbeddedAzuriteBootstrapConfiguration.registerEnvironment(container, environment, properties);
        EmbeddedAzuriteBootstrapConfiguration.setPreStartedAzurite(container);
    }
}
