package com.playtika.testcontainer.couchbase;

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
import org.testcontainers.containers.Network;
import org.testcontainers.couchbase.BucketDefinition;
import org.testcontainers.couchbase.CouchbaseContainer;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.couchbase.CouchbaseProperties.BEAN_NAME_EMBEDDED_COUCHBASE;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.couchbase.enabled", matchIfMissing = true)
@EnableConfigurationProperties(CouchbaseProperties.class)
public class EmbeddedCouchbaseBootstrapConfiguration {

    private static final String COUCHBASE_NETWORK_ALIAS = "couchbase.testcontainer.docker";
    static final int COUCHBASE_INTERNAL_HTTP_PORT = 8091;

    // Set by EmbeddedCouchbaseEnvironmentPostProcessor when it pre-starts the container
    // before the application context refreshes (see that class for why).
    private static volatile CouchbaseContainer preStartedCouchbase;
    private static volatile ToxiproxyClientProxy preStartedProxy;

    static void setPreStartedCouchbase(CouchbaseContainer container) {
        preStartedCouchbase = container;
    }

    static CouchbaseContainer takePreStartedCouchbase() {
        CouchbaseContainer container = preStartedCouchbase;
        preStartedCouchbase = null;
        return container;
    }

    static void setPreStartedProxy(ToxiproxyClientProxy proxy) {
        preStartedProxy = proxy;
    }

    static ToxiproxyClientProxy takePreStartedProxy() {
        ToxiproxyClientProxy proxy = preStartedProxy;
        preStartedProxy = null;
        return proxy;
    }

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "couchbase")
    ToxiproxyClientProxy couchbaseContainerProxy(ToxiproxyClient toxiproxyClient,
                                                  ToxiproxyContainer toxiproxyContainer,
                                                  @Qualifier(BEAN_NAME_EMBEDDED_COUCHBASE) CouchbaseContainer couchbase,
                                                  ConfigurableEnvironment environment) {
        ToxiproxyClientProxy preStarted = takePreStartedProxy();
        if (preStarted != null) {
            return preStarted;
        }
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                couchbase,
                COUCHBASE_INTERNAL_HTTP_PORT,
                "couchbase");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.couchbase", "embeddedCouchbaseToxiProxyInfo", environment);

        return proxy;
    }

    @Bean(name = BEAN_NAME_EMBEDDED_COUCHBASE, destroyMethod = "stop")
    public CouchbaseContainer couchbase(ConfigurableEnvironment environment,
                                        CouchbaseProperties properties,
                                        Optional<Network> network,
                                        ContainerStartupCoordinator startupCoordinator) {
        CouchbaseContainer preStarted = takePreStartedCouchbase();
        if (preStarted != null) {
            // Created, started and registered in the environment by
            // EmbeddedCouchbaseEnvironmentPostProcessor before context refresh.
            return preStarted;
        }

        CouchbaseContainer configuredCouchbase = createCouchbaseContainer(properties, network.orElse(null));

        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredCouchbase, log);
            registerCouchbaseEnvironment(configuredCouchbase, environment, properties);
        });

        return configuredCouchbase;
    }

    static CouchbaseContainer createCouchbaseContainer(CouchbaseProperties properties, Network network) {
        BucketDefinition bucketDefinition = new BucketDefinition(properties.getBucket())
                .withPrimaryIndex(true)
                .withQuota(properties.getBucketRamMb());

        CouchbaseContainer couchbase = new CouchbaseContainer(ContainerUtils.getDockerImageName(properties))
                .withBucket(bucketDefinition)
                .withEnabledServices(properties.getServices())
                .withCredentials(properties.getUser(), properties.getPassword())
                .withNetworkAliases(COUCHBASE_NETWORK_ALIAS);

        if (network != null) {
            couchbase.withNetwork(network);
        }
        return (CouchbaseContainer) configureCommons(couchbase, properties, log);
    }

    static void registerCouchbaseEnvironment(CouchbaseContainer couchbase,
                                             ConfigurableEnvironment environment,
                                             CouchbaseProperties properties) {

        Integer mappedHttpPort = couchbase.getBootstrapHttpDirectPort();
        Integer mappedCarrierPort = couchbase.getBootstrapCarrierDirectPort();
        String host = couchbase.getHost();

        System.setProperty("com.couchbase.bootstrapHttpDirectPort", String.valueOf(mappedHttpPort));
        System.setProperty("com.couchbase.bootstrapCarrierDirectPort", String.valueOf(mappedCarrierPort));

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.couchbase.bootstrapHttpDirectPort", mappedHttpPort);
        map.put("embedded.couchbase.bootstrapCarrierDirectPort", mappedCarrierPort);
        map.put("embedded.couchbase.host", host);
        map.put("embedded.couchbase.bucket", properties.bucket);
        map.put("embedded.couchbase.user", properties.user);
        map.put("embedded.couchbase.password", properties.password);
        map.put("embedded.couchbase.networkAlias", COUCHBASE_NETWORK_ALIAS);

        log.info("Started couchbase server. Connection details {},  " +
                        "Admin UI: http://localhost:{}, user: {}, password: {}",
                map, mappedHttpPort, properties.getUser(), properties.getPassword());

        MapPropertySource propertySource = new MapPropertySource("embeddedCouchbaseInfo", map);
        environment.getPropertySources().addFirst(propertySource);
    }
}
