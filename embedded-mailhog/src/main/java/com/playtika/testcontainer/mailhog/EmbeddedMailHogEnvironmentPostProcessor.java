package com.playtika.testcontainer.mailhog;

import com.playtika.testcontainer.common.utils.ContainerUtils;
import com.playtika.testcontainer.toxiproxy.EmbeddedToxiProxyBootstrapConfiguration;
import com.playtika.testcontainer.toxiproxy.ToxiproxyClientProxy;
import com.playtika.testcontainer.toxiproxy.ToxiproxyHelper;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

/**
 * Pre-starts the MailHog container before the application context refreshes, so that
 * {@code embedded.mailhog.*} connection properties are present in the environment when
 * Spring Boot evaluates bean conditions during configuration-class processing.
 * <p>
 * This is needed because Spring Boot's {@code MailSenderAutoConfiguration} resolves
 * {@code spring.mail.host} (typically {@code ${embedded.mailhog.smtp.toxiproxy.host}})
 * while evaluating its conditions, before any bean (and therefore before the container
 * bean managed by {@code EmbeddedContainersLifecycleBeanPostProcessor}) exists. In the
 * former Spring Cloud bootstrap setup this worked because the bootstrap context completed
 * before the main context was built.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE}, i.e. after config-data processing has loaded
 * {@code application.*} files. The started container is handed over to
 * {@code EmbeddedMailHogBootstrapConfiguration#mailHog} bean method, which reuses it
 * instead of creating a second one. When a toxiproxy proxy is enabled for MailHog, the
 * toxiproxy container and network are pre-started as well (via
 * {@code EmbeddedToxiProxyBootstrapConfiguration#preStartToxiproxy}) and the SMTP proxy
 * is created here, because the mail condition also resolves
 * {@code embedded.mailhog.smtp.toxiproxy.port}; the corresponding bean methods reuse
 * these pre-started instances.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
public class EmbeddedMailHogEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("embedded.containers.enabled", Boolean.class, true)
                || !environment.getProperty("embedded.mailhog.enabled", Boolean.class, true)) {
            return;
        }
        boolean toxiproxyEnabled = Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.enabled", Boolean.class))
                || Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.proxies.mailhog.enabled", Boolean.class));
        ToxiproxyContainer toxiproxy = null;
        Network network = null;
        if (toxiproxyEnabled) {
            toxiproxy = EmbeddedToxiProxyBootstrapConfiguration.preStartToxiproxy(environment);
            network = EmbeddedToxiProxyBootstrapConfiguration.getOrCreatePreStartedNetwork();
        }
        MailHogProperties properties = Binder.get(environment)
                .bind("embedded.mailhog", MailHogProperties.class)
                .orElseGet(MailHogProperties::new);
        GenericContainer<?> container = EmbeddedMailHogBootstrapConfiguration.createMailHogContainer(properties, network);
        ContainerUtils.startAndLogTime(container, log);
        EmbeddedMailHogBootstrapConfiguration.registerMailHogEnvironment(container, environment, properties);
        EmbeddedMailHogBootstrapConfiguration.setPreStartedMailHog(container);
        if (toxiproxyEnabled) {
            ToxiproxyClient client = new ToxiproxyClient(toxiproxy.getHost(), toxiproxy.getControlPort());
            ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                    client, toxiproxy, container, properties.getSmtpPort(), "mailhog");
            ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.mailhog.smtp", "embeddedMailhogSmtpToxiproxyInfo", environment);
            EmbeddedMailHogBootstrapConfiguration.setPreStartedProxy(proxy);
        }
    }
}
