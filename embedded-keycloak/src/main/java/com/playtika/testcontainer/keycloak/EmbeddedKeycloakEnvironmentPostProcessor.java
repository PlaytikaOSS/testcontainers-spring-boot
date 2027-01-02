package com.playtika.testcontainer.keycloak;

import com.playtika.testcontainer.common.utils.ContainerUtils;
import dasniko.testcontainers.keycloak.KeycloakContainer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;

/**
 * Pre-starts the Keycloak container before the application context refreshes, so that
 * {@code embedded.keycloak.*} connection properties are present in the environment when
 * Spring Boot evaluates bean conditions during configuration-class processing.
 * <p>
 * This is needed for the common Spring Security setup where
 * {@code spring.security.oauth2.resourceserver.jwt.issuer-uri} contains
 * {@code ${embedded.keycloak.host}} placeholders: Boot's
 * {@code ConditionalOnIssuerLocationJwtDecoder} resolves that property while evaluating
 * conditions, before any bean (and therefore before the container bean managed by
 * {@code EmbeddedContainersLifecycleBeanPostProcessor}) exists. In the former
 * Spring Cloud bootstrap setup this worked because the bootstrap context completed
 * before the main context was built.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE}, i.e. after config-data processing has loaded
 * {@code application.*} files. The started container is handed over to
 * {@code EmbeddedKeycloakBootstrapConfiguration#keycloakContainer} bean method, which
 * reuses it instead of creating a second one. Skipped when a toxiproxy proxy is enabled
 * for Keycloak, because then the container must join the toxiproxy network created as a
 * bean.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
public class EmbeddedKeycloakEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("embedded.containers.enabled", Boolean.class, true)
                || !environment.getProperty("embedded.keycloak.enabled", Boolean.class, true)) {
            return;
        }
        if (Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.enabled", Boolean.class))
                || Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.proxies.keycloak.enabled", Boolean.class))) {
            log.debug("Skipping Keycloak pre-start in EnvironmentPostProcessor: toxiproxy is enabled");
            return;
        }
        KeycloakProperties properties = Binder.get(environment)
                .bind("embedded.keycloak", KeycloakProperties.class)
                .orElseGet(KeycloakProperties::new);
        ResourceLoader resourceLoader = application.getResourceLoader();
        if (resourceLoader == null) {
            resourceLoader = new DefaultResourceLoader();
        }
        KeycloakContainer container = EmbeddedKeycloakBootstrapConfiguration.createKeycloakContainer(
                properties, resourceLoader, null);
        ContainerUtils.startAndLogTime(container, log);
        EmbeddedKeycloakBootstrapConfiguration.registerEnvironment(container, environment, properties);
        EmbeddedKeycloakBootstrapConfiguration.setPreStartedKeycloak(container);
    }
}
