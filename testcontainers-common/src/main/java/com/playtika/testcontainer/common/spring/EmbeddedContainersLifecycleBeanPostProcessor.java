package com.playtika.testcontainer.common.spring;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.config.InstantiationAwareBeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.testcontainers.containers.GenericContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Ensures every {@link GenericContainer} bean is created (and, in parallel-startup mode,
 * started via {@link ContainerStartupCoordinator#flush()}) before regular beans are
 * populated, and registers the {@code embedded.*} properties those containers publish.
 * <p>
 * Modeled on Spring Boot's {@code TestcontainersLifecycleBeanPostProcessor}
 * ({@code spring-boot-testcontainers}). It replaces the role previously played by the
 * Spring Cloud bootstrap context and {@code ContainerStartupFlushConfiguration}:
 * before any infrastructure bean (explicitly or via {@code dependsOn}) triggers creation
 * of a container, all containers are guaranteed to exist, be started and have registered
 * their {@code embedded.*} properties in the environment.
 * <p>
 * Eager initialization is triggered from {@link #postProcessBeforeInstantiation}, i.e. at
 * the first bean instantiation during singleton pre-instantiation, when all bean
 * definitions and bean post-processors (including configuration-properties binding) are
 * already registered - creating beans earlier, e.g. from a
 * {@code BeanFactoryPostProcessor}, would bypass configuration-properties binding.
 * The {@code isConfigurationFrozen} guard prevents triggering during bean post-processor
 * registration, before auto-configuration bean definitions exist.
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
class EmbeddedContainersLifecycleBeanPostProcessor implements InstantiationAwareBeanPostProcessor {

    private final ConfigurableListableBeanFactory beanFactory;
    private final AtomicReference<State> containersInitialized = new AtomicReference<>(State.UNSTARTED);

    EmbeddedContainersLifecycleBeanPostProcessor(ConfigurableListableBeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    @Override
    public Object postProcessBeforeInstantiation(Class<?> beanClass, String beanName) throws BeansException {
        if (containersInitialized.get() == State.UNSTARTED && beanFactory.isConfigurationFrozen()
                && !isInfrastructureBean(beanClass, beanName)) {
            initializeContainers(beanName);
        }
        return null;
    }

    private boolean isInfrastructureBean(Class<?> beanClass, String beanName) {
        if (BeanPostProcessor.class.isAssignableFrom(beanClass)
                || BeanFactoryPostProcessor.class.isAssignableFrom(beanClass)) {
            return true;
        }
        try {
            return beanFactory.getBeanDefinition(beanName).getRole() == BeanDefinition.ROLE_INFRASTRUCTURE;
        } catch (BeansException ex) {
            return false;
        }
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof GenericContainer<?> && containersInitialized.get() != State.STARTED) {
            initializeContainers(beanName);
        } else if (bean instanceof GenericContainer<?>) {
            // The bean currently being created was excluded from eager initialization;
            // flush covers a task it may have just scheduled in parallel-startup mode.
            flushStartupCoordinator();
        }
        return bean;
    }

    private void initializeContainers(String excludedBeanName) {
        if (!containersInitialized.compareAndSet(State.UNSTARTED, State.STARTING)) {
            return;
        }
        List<String> beanNames = new ArrayList<>(
                List.of(beanFactory.getBeanNamesForType(GenericContainer.class, true, false)));
        for (String beanName : beanFactory.getBeanDefinitionNames()) {
            if (!beanNames.contains(beanName) && isEmbeddedContainerConfigurationBean(beanName)) {
                beanNames.add(beanName);
            }
        }
        beanNames.remove(excludedBeanName);
        if (!getBeans(beanNames)) {
            containersInitialized.set(State.UNSTARTED);
            return;
        }
        log.debug("Initialized container beans '{}'", beanNames);
        if (!flushStartupCoordinator()) {
            containersInitialized.set(State.UNSTARTED);
            return;
        }
        containersInitialized.set(State.STARTED);
    }

    private boolean getBeans(List<String> beanNames) {
        for (String beanName : beanNames) {
            try {
                beanFactory.getBean(beanName);
            } catch (BeanCurrentlyInCreationException ex) {
                return false;
            } catch (BeanCreationException ex) {
                if (ex.contains(BeanCurrentlyInCreationException.class)) {
                    return false;
                }
                // Do not propagate: eager creation failing here would surface as
                // "BeanPostProcessor before instantiation of bean failed" for an
                // unrelated bean. Resetting to UNSTARTED lets the container bean fail
                // naturally, with its own message, when pre-instantiation reaches it
                // (or when a safety-net bean such as allContainers forces it).
                log.debug("Eager creation of container bean '{}' failed; will retry on natural creation", beanName, ex);
                return false;
            }
        }
        return true;
    }

    private boolean isEmbeddedContainerConfigurationBean(String beanName) {
        BeanDefinition definition = beanFactory.getBeanDefinition(beanName);
        String factoryBeanName = definition.getFactoryBeanName();
        if (factoryBeanName == null || !beanFactory.containsBeanDefinition(factoryBeanName)) {
            return false;
        }
        String factoryBeanClassName = beanFactory.getBeanDefinition(factoryBeanName).getBeanClassName();
        if (factoryBeanClassName == null) {
            return false;
        }
        return factoryBeanClassName.startsWith("com.playtika.testcontainer.")
                && factoryBeanClassName.endsWith("BootstrapConfiguration");
    }

    private boolean flushStartupCoordinator() {
        try {
            ContainerStartupCoordinator coordinator = beanFactory.getBeanProvider(ContainerStartupCoordinator.class)
                    .getIfAvailable();
            if (coordinator != null) {
                coordinator.flush();
            }
            return true;
        } catch (BeanCurrentlyInCreationException ex) {
            log.debug("Skipping startup coordinator flush: bean currently in creation", ex);
            return false;
        }
    }

    private enum State {
        UNSTARTED, STARTING, STARTED
    }
}
