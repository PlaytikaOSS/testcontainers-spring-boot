package com.playtika.testcontainer.oracle;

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
import org.testcontainers.containers.OracleContainer;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.oracle.OracleProperties.BEAN_NAME_EMBEDDED_ORACLE;
import static com.playtika.testcontainer.oracle.OracleProperties.ORACLE_DB;
import static com.playtika.testcontainer.oracle.OracleProperties.ORACLE_PORT;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.oracle.enabled", matchIfMissing = true)
@EnableConfigurationProperties(OracleProperties.class)
public class EmbeddedOracleBootstrapConfiguration {

    private static final String ORACLE_NETWORK_ALIAS = "oracle.testcontainer.docker";

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "oracle")
    ToxiproxyClientProxy oracleContainerProxy(ToxiproxyClient toxiproxyClient,
                                               ToxiproxyContainer toxiproxyContainer,
                                               @Qualifier(BEAN_NAME_EMBEDDED_ORACLE) OracleContainer oracle,
                                               ConfigurableEnvironment environment) {
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                oracle,
                ORACLE_PORT,
                "oracle");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.oracle", "embeddedOracleToxiproxyInfo", environment);

        return proxy;
    }

    @Bean(name = BEAN_NAME_EMBEDDED_ORACLE, destroyMethod = "stop")
    public OracleContainer oracle(ConfigurableEnvironment environment,
                                  OracleProperties properties,
                                  Optional<Network> network,
                                  ContainerStartupCoordinator startupCoordinator) {

        OracleContainer oracle =
                new OracleContainer(ContainerUtils.getDockerImageName(properties))
                        .withUsername(properties.getUser())
                        .withPassword(properties.getPassword())
                        .withInitScript(properties.initScriptPath)
                        .withNetworkAliases(ORACLE_NETWORK_ALIAS);

        network.ifPresent(oracle::withNetwork);
        OracleContainer configuredOracle = (OracleContainer) configureCommons(oracle, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredOracle, log);
            registerOracleEnvironment(configuredOracle, environment, properties);
        });
        return configuredOracle;
    }

    private void registerOracleEnvironment(OracleContainer oracle,
                                           ConfigurableEnvironment environment,
                                           OracleProperties properties) {
        Integer mappedPort = oracle.getMappedPort(ORACLE_PORT);
        String host = oracle.getHost();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.oracle.port", mappedPort);
        map.put("embedded.oracle.host", host);
        map.put("embedded.oracle.database", properties.getDatabase());
        map.put("embedded.oracle.user", properties.getUser());
        map.put("embedded.oracle.password", properties.getPassword());
        map.put("embedded.oracle.networkAlias", ORACLE_NETWORK_ALIAS);
        map.put("embedded.oracle.internalPort", ORACLE_PORT);

        String jdbcURL = "jdbc:oracle://{}:{}/{}";
        log.info("Started oracle server. Connection details: {}, " +
                "JDBC connection url: " + jdbcURL, map, host, mappedPort, ORACLE_DB);

        MapPropertySource propertySource = new MapPropertySource("embeddedOracleInfo", map);
        environment.getPropertySources().addFirst(propertySource);
    }
}
