package com.playtika.testcontainer.opensearch;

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
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.opensearch.OpenSearchProperties.BEAN_NAME_EMBEDDED_OPEN_SEARCH;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.opensearch.enabled", matchIfMissing = true)
@EnableConfigurationProperties(OpenSearchProperties.class)
public class EmbeddedOpenSearchBootstrapConfiguration {

    private static final String OPENSEARCH_NETWORK_ALIAS = "opensearch.testcontainer.docker";

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "opensearch")
    ToxiproxyClientProxy opensearchContainerProxy(ToxiproxyClient toxiproxyClient,
                                                   ToxiproxyContainer toxiproxyContainer,
                                                   @Qualifier(BEAN_NAME_EMBEDDED_OPEN_SEARCH) GenericContainer<?> opensearch,
                                                   OpenSearchProperties properties,
                                                   ConfigurableEnvironment environment) {
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                opensearch,
                properties.getHttpPort(),
                "opensearch");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.opensearch", "embeddedOpenSearchToxiproxyInfo", environment);

        return proxy;
    }

    @ConditionalOnMissingBean(name = BEAN_NAME_EMBEDDED_OPEN_SEARCH)
    @Bean(name = BEAN_NAME_EMBEDDED_OPEN_SEARCH, destroyMethod = "stop")
    public GenericContainer openSearch(ConfigurableEnvironment environment,
                                          OpenSearchProperties properties,
                                          Optional<Network> network,
                                          ContainerStartupCoordinator startupCoordinator) {

        GenericContainer openSearch = OpenSearchContainerFactory.create(properties)
                .withNetworkAliases(OPENSEARCH_NETWORK_ALIAS);
        network.ifPresent(openSearch::withNetwork);
        GenericContainer configuredOpenSearch = configureCommons(openSearch, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredOpenSearch, log);
            registerOpenSearchEnvironment(configuredOpenSearch, environment, properties);
        });
        return configuredOpenSearch;
    }

    private void registerOpenSearchEnvironment(GenericContainer openSearch,
                                               ConfigurableEnvironment environment,
                                               OpenSearchProperties properties) {
        Integer httpPort = openSearch.getMappedPort(properties.getHttpPort());
        Integer transportPort = openSearch.getMappedPort(properties.getTransportPort());
        String host = openSearch.getHost();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.opensearch.clusterName", properties.getClusterName());
        map.put("embedded.opensearch.host", host);
        map.put("embedded.opensearch.httpPort", httpPort);
        map.put("embedded.opensearch.transportPort", transportPort);
        map.put("embedded.opensearch.networkAlias", OPENSEARCH_NETWORK_ALIAS);
        map.put("embedded.opensearch.internalHttpPort", properties.getHttpPort());
        map.put("embedded.opensearch.internalTransportPort", properties.getTransportPort());

        log.info("Started OpenSearch server. Connection details: {}", map);

        MapPropertySource propertySource = new MapPropertySource("embeddedOpenSearchInfo", map);
        environment.getPropertySources().addFirst(propertySource);
    }
}
