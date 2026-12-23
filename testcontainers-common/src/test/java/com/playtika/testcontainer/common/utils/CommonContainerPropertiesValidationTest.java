package com.playtika.testcontainer.common.utils;

import com.playtika.testcontainer.common.properties.CommonContainerProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class CommonContainerPropertiesValidationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
        .withUserConfiguration(TestPropertiesConfiguration.class);

    @Test
    void validListElementsAreAccepted() {
        context
            .withPropertyValues(
                "embedded.test.files-to-include[0].classpath-resource=a.txt",
                "embedded.test.files-to-include[0].container-path=/a.txt",
                "embedded.test.tmp-fs.mounts[0].folder=/tmp/x",
                "embedded.test.tmp-fs.mounts[0].options=rw")
            .run(it -> assertThat(it).hasNotFailed());
    }

    @Test
    void filesToIncludeElementsAreValidated() {
        context
            .withPropertyValues("embedded.test.files-to-include[0].classpath-resource=a.txt")
            .run(it -> {
                assertThat(it).hasFailed();
                assertThat(it).getFailure().hasRootCauseExactlyInstanceOf(BindValidationException.class)
                    .rootCause().hasMessageContaining("on field 'filesToInclude[0].containerPath'");
            });
    }

    @Test
    void tmpFsMountsElementsAreValidated() {
        context
            .withPropertyValues("embedded.test.tmp-fs.mounts[0].options=rw")
            .run(it -> {
                assertThat(it).hasFailed();
                assertThat(it).getFailure().hasRootCauseExactlyInstanceOf(BindValidationException.class)
                    .rootCause().hasMessageContaining("on field 'tmpFs.mounts[0].folder'");
            });
    }

    @TestConfiguration
    @EnableConfigurationProperties(TestProperties.class)
    static class TestPropertiesConfiguration {
    }

    @ConfigurationProperties("embedded.test")
    static class TestProperties extends CommonContainerProperties {
        @Override
        public String getDefaultDockerImage() {
            return null;
        }
    }
}
