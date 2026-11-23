package com.dockyard.server.config;


import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.dockyard.server.common.mybatis.DateTimeInterceptor;
import com.dockyard.server.common.mybatis.PrintSqlInterceptor;
import org.apache.ibatis.session.AutoMappingBehavior;
import org.apache.ibatis.session.ExecutorType;
import org.springframework.context.annotation.Bean;


/**
 * MyBatis configuration - global settings and pagination interceptor
 */
@org.springframework.context.annotation.Configuration
public class MyBatisConfig {

    @Bean
    public MybatisConfiguration mybatisConfiguration() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        // Global mapper-level caching is disabled
        configuration.setCacheEnabled(false);
        // Lazy-load associated objects on demand for performance
        configuration.setLazyLoadingEnabled(true);
        // Allow column labels in place of column names
        configuration.setUseColumnLabel(true);
        // Nested resultMap support: FULL, PARTIAL
        configuration.setAutoMappingBehavior(AutoMappingBehavior.PARTIAL);
        // Executor type for batch ops: BATCH caches SQL but loses update/delete affected-row counts,
        // so SIMPLE it is
        configuration.setDefaultExecutorType(ExecutorType.SIMPLE);
        // Allow row bounds on nested statements; false keeps them disabled
        configuration.setSafeRowBoundsEnabled(false);
        // Load associated fields on demand (fields decided by the SQL), not all columns of the
        // joined table, for performance
        configuration.setAggressiveLazyLoading(false);
        // Statement timeout: 30 seconds
        configuration.setDefaultStatementTimeout(30);
        // map-underscore-to-camel-case; without it, snake_case columns cannot map to camelCase fields
        configuration.setMapUnderscoreToCamelCase(true);

        // Pagination interceptor
        configuration.addInterceptor(mybatisPlusInterceptor());
        // Time annotation interceptor
        configuration.addInterceptor(dateTimeInterceptor());
        // SQL printing interceptor
        configuration.addInterceptor(printSqlInterceptor());
        return configuration;
    }


    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    @Bean
    public DateTimeInterceptor dateTimeInterceptor() {
        return new DateTimeInterceptor();
    }

    @Bean
    public PrintSqlInterceptor printSqlInterceptor() {
        return new PrintSqlInterceptor();
    }

}
