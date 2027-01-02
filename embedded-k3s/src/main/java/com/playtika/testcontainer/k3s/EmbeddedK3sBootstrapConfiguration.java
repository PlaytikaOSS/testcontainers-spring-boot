package com.playtika.testcontainer.k3s;

import com.playtika.testcontainer.common.spring.ContainerStartupCoordinator;
import com.playtika.testcontainer.common.spring.DockerPresenceBootstrapConfiguration;
import com.playtika.testcontainer.common.utils.ContainerUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.LogMessageWaitStrategy;
import org.testcontainers.k3s.K3sContainer;

import java.util.LinkedHashMap;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.k3s.K3sProperties.EMBEDDED_K3S;

@Slf4j
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.k3s.enabled", matchIfMissing = true)
@EnableConfigurationProperties(K3sProperties.class)
public class EmbeddedK3sBootstrapConfiguration {

    private static final String K3S_NETWORK_ALIAS = "k3s.testcontainer.docker";

    @Bean(name = EMBEDDED_K3S, destroyMethod = "stop")
    public K3sContainer k3s(ConfigurableEnvironment environment,
                            K3sProperties properties,
                            Optional<Network> network,
                            ContainerStartupCoordinator startupCoordinator) {
        K3sContainer k3sContainer = new K3sContainer(ContainerUtils.getDockerImageName(properties));
        k3sContainer
                .withCommand(new String[]{"server", "--tls-san=" + k3sContainer.getHost()})
                .withExposedPorts(properties.getPort())
                .waitingFor(new LogMessageWaitStrategy().withRegEx(".*Node controller sync successful.*"))
                .withNetworkAliases(K3S_NETWORK_ALIAS);

        network.ifPresent(k3sContainer::withNetwork);

        K3sContainer configuredK3sContainer = (K3sContainer) configureCommons(k3sContainer, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredK3sContainer, log);
            registerK3sEnvironment(configuredK3sContainer, environment, properties);
            log.info("Started K3s");
        });

        return configuredK3sContainer;
    }

    private void registerK3sEnvironment(K3sContainer k3s,
                                        ConfigurableEnvironment environment,
                                        K3sProperties properties) {
        String kubeConfigYaml = k3s.getKubeConfigYaml();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.k3s.kubeconfig", kubeConfigYaml);
        map.put("embedded.k3s.networkAlias", K3S_NETWORK_ALIAS);
        map.put("embedded.k3s.internalPort", properties.getPort());

        MapPropertySource propertySource = new MapPropertySource("embeddedK3sInfo", map);
        environment.getPropertySources().addFirst(propertySource);
    }

}
