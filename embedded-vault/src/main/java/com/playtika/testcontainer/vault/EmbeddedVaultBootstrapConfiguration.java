package com.playtika.testcontainer.vault;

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
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.containers.Network;
import org.testcontainers.toxiproxy.ToxiproxyContainer;
import org.testcontainers.vault.VaultContainer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import static com.playtika.testcontainer.common.utils.ContainerUtils.configureCommons;
import static com.playtika.testcontainer.vault.VaultProperties.BEAN_NAME_EMBEDDED_VAULT;
import static org.springframework.core.Ordered.HIGHEST_PRECEDENCE;

@Slf4j
@Order(HIGHEST_PRECEDENCE)
@AutoConfiguration
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
@ConditionalOnProperty(name = "embedded.vault.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(VaultProperties.class)
public class EmbeddedVaultBootstrapConfiguration {

    private static final String VAULT_NETWORK_ALIAS = "vault.testcontainer.docker";

    @Bean
    @ConditionalOnToxiProxyEnabled(module = "vault")
    ToxiproxyClientProxy vaultContainerProxy(ToxiproxyClient toxiproxyClient,
                                              ToxiproxyContainer toxiproxyContainer,
                                              @Qualifier(BEAN_NAME_EMBEDDED_VAULT) VaultContainer vault,
                                              ConfigurableEnvironment environment,
                                              VaultProperties properties) {
        ToxiproxyClientProxy proxy = ToxiproxyHelper.createProxy(
                toxiproxyClient,
                toxiproxyContainer,
                vault,
                properties.getPort(),
                "vault");

        ToxiproxyHelper.registerProxyEnvironment(proxy, "embedded.vault", "embeddedVaultToxiproxyInfo", environment);

        return proxy;
    }

    @Bean(name = BEAN_NAME_EMBEDDED_VAULT, destroyMethod = "stop")
    public VaultContainer vault(ConfigurableEnvironment environment,
                                VaultProperties properties,
                                Optional<Network> network,
                                ContainerStartupCoordinator startupCoordinator) {

        VaultContainer vault = new VaultContainer<>(ContainerUtils.getDockerImageName(properties))
                .withVaultToken(properties.getToken())
                .withNetworkAliases(VAULT_NETWORK_ALIAS);

        network.ifPresent(vault::withNetwork);

        String[] secrets = properties.getSecrets().entrySet().stream()
                .map(entry -> String.format("%s=%s", entry.getKey(), entry.getValue()))
                .toArray(String[]::new);

        if (secrets.length > 0) {
            vault.withInitCommand("kv put " + properties.getPath() + " " + String.join(" ", secrets));
        }

        if (properties.isCasEnabled()) {
            log.info("Enabling cas for mount secret");
            vault.withInitCommand("write secret/config cas_required=true");
        }

        if (!properties.getCasEnabledForSubPaths().isEmpty()) {
            enableCasForSubPaths(properties.getCasEnabledForSubPaths(), vault);
        }

        VaultContainer configuredVault = (VaultContainer) configureCommons(vault, properties, log);
        startupCoordinator.schedule(() -> {
            ContainerUtils.startAndLogTime(configuredVault, log);
            registerVaultEnvironment(configuredVault, environment, properties);
        });
        return configuredVault;
    }

    private void registerVaultEnvironment(VaultContainer vault, ConfigurableEnvironment environment, VaultProperties properties) {
        Integer mappedPort = vault.getMappedPort(properties.getPort());
        String host = vault.getHost();

        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("embedded.vault.host", host);
        map.put("embedded.vault.port", mappedPort);
        map.put("embedded.vault.token", properties.getToken());
        map.put("embedded.vault.networkAlias", VAULT_NETWORK_ALIAS);
        map.put("embedded.vault.internalPort", properties.getPort());

        log.info("Started vault. Connection Details: {}, Connection URI: http://{}:{}", map, host, mappedPort);

        MapPropertySource propertySource = new MapPropertySource("embeddedVaultInfo", map);
        environment.getPropertySources().addFirst(propertySource);

        // Previously, secrets became environment properties via Spring Cloud Vault's
        // bootstrap-phase VaultPropertySourceLocator. Without bootstrap, expose the
        // configured KV secrets directly so placeholders like ${secret_one} keep working.
        if (!properties.getSecrets().isEmpty()) {
            MapPropertySource secretsPropertySource = new MapPropertySource(
                    "embeddedVaultSecrets", new LinkedHashMap<>(properties.getSecrets()));
            environment.getPropertySources().addFirst(secretsPropertySource);
        }
    }


    private void enableCasForSubPaths(List<String> subPaths, VaultContainer vault) {
        for (String subPath : subPaths) {
            if (!subPath.isEmpty()) {
                log.info("Vault: Enabling cas for sub path {}", subPath);
                vault.withInitCommand("kv metadata put -cas-required=true secret/" + subPath);
            }
        }
    }
}
