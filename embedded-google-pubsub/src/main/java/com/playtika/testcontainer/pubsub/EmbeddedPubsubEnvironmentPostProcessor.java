package com.playtika.testcontainer.pubsub;

import com.playtika.testcontainer.common.utils.ContainerUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.testcontainers.gcloud.PubSubEmulatorContainer;

/**
 * Pre-starts the PubSub emulator container before the application context refreshes, so
 * that {@code embedded.google.pubsub.*} connection properties are present in the
 * environment when Spring Boot evaluates bean conditions during configuration-class
 * processing.
 * <p>
 * This is needed because Spring Cloud GCP's {@code GcpPubSubEmulatorAutoConfiguration}
 * resolves {@code spring.cloud.gcp.pubsub.emulator-host} (typically
 * {@code ${embedded.google.pubsub.host}:${embedded.google.pubsub.port}}) while evaluating
 * the condition on its {@code transportChannelProvider} bean, before any bean (and
 * therefore before the container bean managed by
 * {@code EmbeddedContainersLifecycleBeanPostProcessor}) exists. In the former Spring
 * Cloud bootstrap setup this worked because the bootstrap context completed before the
 * main context was built.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE}, i.e. after config-data processing has loaded
 * {@code application.*} files. The started container is handed over to
 * {@code EmbeddedPubsubBootstrapConfiguration#pubsub} bean method, which reuses it instead
 * of creating a second one. Skipped when a toxiproxy proxy is enabled for PubSub, because
 * then the container must join the toxiproxy network created as a bean.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
public class EmbeddedPubsubEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("embedded.containers.enabled", Boolean.class, true)
                || !environment.getProperty("embedded.google.pubsub.enabled", Boolean.class, true)) {
            return;
        }
        if (Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.enabled", Boolean.class))
                || Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.proxies.google.pubsub.enabled", Boolean.class))) {
            log.debug("Skipping PubSub pre-start in EnvironmentPostProcessor: toxiproxy is enabled");
            return;
        }
        PubsubProperties properties = Binder.get(environment)
                .bind("embedded.google.pubsub", PubsubProperties.class)
                .orElseGet(PubsubProperties::new);
        PubSubEmulatorContainer container = EmbeddedPubsubBootstrapConfiguration.createPubsubContainer(properties, null);
        ContainerUtils.startAndLogTime(container, log);
        EmbeddedPubsubBootstrapConfiguration.registerPubsubEnvironment(container, environment, properties);
        EmbeddedPubsubBootstrapConfiguration.setPreStartedPubsub(container);
    }
}
