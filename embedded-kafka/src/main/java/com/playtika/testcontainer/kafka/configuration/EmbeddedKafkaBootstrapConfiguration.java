package com.playtika.testcontainer.kafka.configuration;

import com.playtika.testcontainer.common.spring.DockerPresenceBootstrapConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@AutoConfigureOrder
@ConditionalOnExpression("${embedded.containers.enabled:true}")
@AutoConfigureAfter(DockerPresenceBootstrapConfiguration.class)
public class EmbeddedKafkaBootstrapConfiguration {

    @Import(value = {
            KafkaContainerConfiguration.class,
            SchemaRegistryContainerConfiguration.class,
    })
    @Configuration
    public static class AllConfigurations {
    }
}