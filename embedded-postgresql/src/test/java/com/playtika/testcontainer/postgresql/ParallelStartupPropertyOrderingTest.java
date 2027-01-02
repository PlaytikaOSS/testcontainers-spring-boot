package com.playtika.testcontainer.postgresql;

import com.playtika.testcontainer.common.spring.ContainerStartupCoordinatorConfiguration;
import com.playtika.testcontainer.common.spring.ContainerStartupFlushConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Import;

import static com.playtika.testcontainer.postgresql.FakeScheduledContainerBootstrapConfiguration.PROPERTY_VALUE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * In the single (non-bootstrap) application context, a scheduled container start must be
 * flushed - container created, started, connection properties registered - before beans
 * depending on the container are created (where beans like Spring Boot's
 * {@code DataSourceProperties} bind {@code spring.datasource.*} placeholders). This proves
 * that guarantee under {@code embedded.containers.parallelStartup=true}, using a fake
 * container bean ({@link FakeScheduledContainerBootstrapConfiguration}) that schedules a
 * property registration instead of starting a real container, so no Docker is needed.
 * {@code TestConfiguration} is intentionally not the shared
 * {@code dummyapp.TestApplication} so no {@code DataSourceAutoConfiguration} gets pulled
 * in - this test never activates the "enabled" profile, so {@code spring.datasource.url}
 * is never set. The {@code @DependsOn} on {@code propertyHolder} mirrors what
 * {@code *DependenciesAutoConfiguration} post-processors add to real infrastructure beans.
 */
@SpringBootTest(
        classes = ParallelStartupPropertyOrderingTest.TestConfiguration.class,
        properties = {
                "embedded.postgresql.enabled=false",
                "embedded.containers.parallelStartup=true"
        }
)
class ParallelStartupPropertyOrderingTest {

    @Autowired
    private PropertyHolder propertyHolder;

    @Test
    void scheduledPropertyIsAvailableBeforeMainContextBeanCreation() {
        assertThat(propertyHolder.value()).isEqualTo(PROPERTY_VALUE);
    }

    @Configuration
    @Import({FakeScheduledContainerBootstrapConfiguration.class,
            ContainerStartupCoordinatorConfiguration.class,
            ContainerStartupFlushConfiguration.class})
    static class TestConfiguration {

        @Bean
        @DependsOn("fakeScheduledContainer")
        PropertyHolder propertyHolder(@Value("${" + FakeScheduledContainerBootstrapConfiguration.PROPERTY_NAME + "}") String value) {
            return new PropertyHolder(value);
        }
    }

    record PropertyHolder(String value) {
    }
}
