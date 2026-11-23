package com.dockyard.server.common.context;

import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Static holder for the Spring ApplicationContext. Lets non-Spring-managed objects
 * (e.g. MyBatis interceptors created via {@code new}) read configuration properties.
 */
@Component
public class ApplicationContextHolder implements ApplicationContextAware {

    private static volatile ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        ApplicationContextHolder.applicationContext = applicationContext;
    }

    public static ApplicationContext getApplicationContext() {
        return applicationContext;
    }

    /** Read a property from the Spring Environment; falls back to the default when unavailable */
    public static String getProperty(String key, String defaultValue) {
        ApplicationContext ctx = applicationContext;
        if (ctx == null) {
            return defaultValue;
        }
        try {
            Environment env = ctx.getEnvironment();
            return env.getProperty(key, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static <T> T getBean(Class<T> requiredType) {
        return applicationContext.getBean(requiredType);
    }
}
