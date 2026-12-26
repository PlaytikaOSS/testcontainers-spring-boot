package com.playtika.testcontainer.db2;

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
import org.springframework.util.StringUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.LogMessageWaitStrategy;
import org.testcontainers.containers.wait.strategy.WaitStrategy;
import org.testcontainers.db2.Db2Container;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.db2.Db2Properties.BEAN_NAME_EMBEDDED_DB2;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.db2.enabled", matchIfMissing = true)
@EnableConfigurationProperties(Db2Properties.class)
public class EmbeddedDb2BootstrapConfiguration {

    private static final String DB2_NETWORK_ALIAS = "db2.testcontainer.docker";

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "db2")
    ToxiproxyClientProxy db2ContainerProxy(ToxiproxyClient toxiproxyClient,
                                            ToxiproxyContainer toxiproxyContainer,
                                            @Qualifier(BEAN_NAME_EMBEDDED_DB2) GenericContainer<?> db2,
                                            ConfigurableEnvironment environment) {
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                db2,
                Db2Container.DB2_PORT,
                "db2");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.db2", "embeddedDb2ToxiproxyInfo", environment);

        return proxy;
    }

    @Bean(name = BEAN_NAME_EMBEDDED_DB2, destroyMethod = "stop")
    public Db2Container db2(ConfigurableEnvironment environment,
                            Db2Properties properties,
                            Optional<Network> network,
                            ContainerStartupCoordinator startupCoordinator) {
        Db2Container db2Container = new Db2Container(ContainerUtils.getDockerImageName(properties))
                .withDatabaseName(properties.getDatabase())
                .withUsername(properties.getUser())
                .withPassword(properties.getPassword())
                .withInitScript(properties.getInitScriptPath())
                .withNetworkAliases(DB2_NETWORK_ALIAS);

        network.ifPresent(db2Container::withNetwork);

        String startupLogCheckRegex = properties.getStartupLogCheckRegex();
        if (StringUtils.hasLength(startupLogCheckRegex)) {
            WaitStrategy waitStrategy = new LogMessageWaitStrategy()
                    .withRegEx(startupLogCheckRegex);
            db2Container.waitingFor(waitStrategy);
        }

        if (properties.isAcceptLicence()) {
            db2Container.acceptLicense();
        }

        Db2Container configuredDb2Container = (Db2Container) configureCommons(db2Container, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredDb2Container, log);
            registerDb2Environment(configuredDb2Container, environment, properties);
        });

        return configuredDb2Container;
    }

    private void registerDb2Environment(Db2Container db2Container,
                                        ConfigurableEnvironment environment,
                                        Db2Properties properties) {
        Integer mappedPort = db2Container.getMappedPort(Db2Container.DB2_PORT);
        String host = db2Container.getHost();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.db2.port", mappedPort);
        map.put("embedded.db2.host", host);
        map.put("embedded.db2.database", properties.getDatabase());
        map.put("embedded.db2.user", properties.getUser());
        map.put("embedded.db2.password", properties.getPassword());
        map.put("embedded.db2.networkAlias", DB2_NETWORK_ALIAS);
        map.put("embedded.db2.internalPort", Db2Container.DB2_PORT);

        String jdbcURL = "jdbc:db2://{}:{}/{}";
        log.info("Started db2 server. Connection details: {}, " +
                "JDBC connection url: " + jdbcURL, map, host, mappedPort, properties.getDatabase());

        MapPropertySource propertySource = new MapPropertySource("embeddedDb2Info", map);
        environment.getPropertySources().addFirst(propertySource);
    }

}
