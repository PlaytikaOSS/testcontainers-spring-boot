package com.playtika.testcontainer.cockroach;

import com.playtika.testcontainer.common.spring.ContainerStartupCoordinator;
import com.playtika.testcontainer.common.spring.DockerPresenceBootstrapConfiguration;
import com.playtika.testcontainer.common.utils.ContainerUtils;
import com.playtika.testcontainer.toxiproxy.ToxiproxyClientProxy;
import com.playtika.testcontainer.toxiproxy.ToxiproxyHelper;
import com.playtika.testcontainer.toxiproxy.condition.ConditionalOnToxiProxyEnabled;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.cockroachdb.CockroachContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.cockroach.CockroachDBProperties.BEAN_NAME_EMBEDDED_COCKROACHDB;
import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.cockroach.enabled", matchIfMissing = true)
@EnableConfigurationProperties(CockroachDBProperties.class)
public class EmbeddedCockroachDBBootstrapConfiguration {

    private static final String COCKROACHDB_NETWORK_ALIAS = "сockroachdb.testcontainer.docker";

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "cockroach")
    ToxiproxyClientProxy cockroachContainerProxy(ToxiproxyClient toxiproxyClient,
                                                  ToxiproxyContainer toxiproxyContainer,
                                                  @Qualifier(BEAN_NAME_EMBEDDED_COCKROACHDB) CockroachContainer cockroachContainer,
                                                  ConfigurableEnvironment environment) {
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                cockroachContainer,
                CockroachDBProperties.PORT,
                "cockroach");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.cockroach", "embeddedСockroachdbToxiproxyInfo", environment);

        return proxy;
    }

    @Bean(name = BEAN_NAME_EMBEDDED_COCKROACHDB, destroyMethod = "stop")
    public CockroachContainer cockroach(ConfigurableEnvironment environment,
                                          CockroachDBProperties properties,
                                          Optional<Network> network,
                                          ContainerStartupCoordinator startupCoordinator) throws Exception {

        CockroachContainer cockroachContainer = new CockroachContainer(ContainerUtils.getDockerImageName(properties))
                .withInitScript(properties.getInitScriptPath())
                .withNetworkAliases(COCKROACHDB_NETWORK_ALIAS);

        network.ifPresent(cockroachContainer::withNetwork);

        CockroachContainer configuredCockroachContainer = (CockroachContainer) configureCommons(cockroachContainer, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredCockroachContainer, log);
            registerCockroachDBEnvironment(configuredCockroachContainer, environment);
        });
        return configuredCockroachContainer;
    }

    private void registerCockroachDBEnvironment(CockroachContainer cockroach,
                                                ConfigurableEnvironment environment) {
        Integer mappedPort = cockroach.getMappedPort(CockroachDBProperties.PORT);
        String host = cockroach.getHost();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.cockroach.port", mappedPort);
        map.put("embedded.cockroach.host", host);
        map.put("embedded.cockroach.schema", cockroach.getDatabaseName());
        map.put("embedded.cockroach.user", cockroach.getUsername());
        map.put("embedded.cockroach.password", cockroach.getPassword());
        map.put("embedded.cockroach.networkAlias", COCKROACHDB_NETWORK_ALIAS);
        map.put("embedded.cockroach.internalPort", CockroachDBProperties.PORT);

        String jdbcURL = "jdbc:postgresql://{}:{}/{}";
        log.info("Started CockroachDB server. Connection details: {}, " +
                "JDBC connection url: " + jdbcURL, map, host, mappedPort, cockroach.getDatabaseName());

        MapPropertySource propertySource = new MapPropertySource("embeddedCockroachDBInfo", map);
        environment.getPropertySources().addFirst(propertySource);
    }
}
