package com.playtika.testcontainer.couchbase;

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
import org.testcontainers.containers.Network;
import org.testcontainers.couchbase.CouchbaseContainer;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

/**
 * Pre-starts the Couchbase container before the application context refreshes, so that
 * {@code embedded.couchbase.*} connection properties are present in the environment when
 * Spring Boot evaluates bean conditions during configuration-class processing.
 * <p>
 * This is needed because Spring Boot's {@code CouchbaseAutoConfiguration} resolves the
 * {@code spring.couchbase.connection-string} property (typically containing
 * {@code ${embedded.couchbase.host}} placeholders) while evaluating its conditions,
 * before any bean (and therefore before the container bean managed by
 * {@code EmbeddedContainersLifecycleBeanPostProcessor}) exists. In the former Spring
 * Cloud bootstrap setup this worked because the bootstrap context completed before the
 * main context was built.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE}, i.e. after config-data processing has loaded
 * {@code application.*} files. The started container is handed over to
 * {@code EmbeddedCouchbaseBootstrapConfiguration#couchbase} bean method, which reuses it
 * instead of creating a second one. When a toxiproxy proxy is enabled for Couchbase, the
 * toxiproxy container and network are pre-started as well (via
 * {@code EmbeddedToxiProxyBootstrapConfiguration#preStartToxiproxy}) and the Couchbase
 * proxy is created here, because the connection-string condition also resolves
 * {@code embedded.couchbase.toxiproxy.port}; the corresponding bean methods reuse these
 * pre-started instances.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
public class EmbeddedCouchbaseEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty("embedded.containers.enabled", Boolean.class, true)
                || !environment.getProperty("embedded.couchbase.enabled", Boolean.class, true)) {
            return;
        }
        boolean toxiproxyEnabled = Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.enabled", Boolean.class))
                || Boolean.TRUE.equals(environment.getProperty("embedded.toxiproxy.proxies.couchbase.enabled", Boolean.class));
        ToxiproxyContainer toxiproxy = null;
        Network network = null;
        if (toxiproxyEnabled) {
            toxiproxy = EmbeddedToxiProxyBootstrapConfiguration.preStartToxiproxy(environment);
            network = EmbeddedToxiProxyBootstrapConfiguration.getOrCreatePreStartedNetwork();
        }
        CouchbaseProperties properties = Binder.get(environment)
                .bind("embedded.couchbase", CouchbaseProperties.class)
                .orElseGet(CouchbaseProperties::new);
        CouchbaseContainer container = EmbeddedCouchbaseBootstrapConfiguration.createCouchbaseContainer(properties, network);
        ContainerUtils.startAndLogTime(container, log);
        EmbeddedCouchbaseBootstrapConfiguration.registerCouchbaseEnvironment(container, environment, properties);
        EmbeddedCouchbaseBootstrapConfiguration.setPreStartedCouchbase(container);
        if (toxiproxyEnabled) {
            ToxiproxyClient client = new ToxiproxyClient(toxiproxy.getHost(), toxiproxy.getControlPort());
            ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                    client, toxiproxy, container,
                    EmbeddedCouchbaseBootstrapConfiguration.COUCHBASE_INTERNAL_HTTP_PORT, "couchbase");
            ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.couchbase", "embeddedCouchbaseToxiProxyInfo", environment);
            EmbeddedCouchbaseBootstrapConfiguration.setPreStartedProxy(proxy);
        }
    }
}
