package com.dockyard.server.common.mybatis;

import java.text.DateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;

import cn.hutool.json.JSONUtil;
import com.dockyard.server.common.context.ApplicationContextHolder;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.type.TypeHandlerRegistry;
import org.springframework.util.CollectionUtils;

/**
 * Prints fully-inlined SQL (placeholders replaced with bound parameters) with a
 * short result-set preview. Enabled via {@code dockyard.mybatis.print-sql};
 * when unset, defaults to on for non-prod profiles and off for prod, because
 * serializing SQL parameters and result rows can multiply heap usage on large queries.
 */
@Intercepts({
        @Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}),
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class})
})
public class PrintSqlInterceptor implements Interceptor {

    private static final String PRINT_SQL_ENABLED_KEY = "dockyard.mybatis.print-sql";
    private static final String PROFILES_ACTIVE_PROPERTY = "spring.profiles.active";
    private static final String PROFILES_ACTIVE_ENV = "SPRING_PROFILES_ACTIVE";
    private static final String PROFILE_PROD = "prod";
    /** Max preview length of a single object/row, to avoid serializing huge columns */
    private static final int PREVIEW_MAX_LENGTH = 500;
    /** How many result rows to preview; the rest is reported as a total count only */
    private static final int PREVIEW_ROWS = 3;

    /** Resolved switch, cached after first evaluation to avoid re-reading config per SQL */
    private volatile Boolean printSqlEnabled;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        if (!isPrintSqlEnabled()) {
            return invocation.proceed();
        }

        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("----------------------------\n");

        try {
            MappedStatement mappedStatement = (MappedStatement) invocation.getArgs()[0];
            Object parameter = null;
            if (invocation.getArgs().length > 1) {
                parameter = invocation.getArgs()[1];
            }
            String sqlId = mappedStatement.getId();
            BoundSql boundSql = mappedStatement.getBoundSql(parameter);
            Configuration configuration = mappedStatement.getConfiguration();
            String sql = getSql(configuration, boundSql, sqlId);
            stringBuilder.append("|--sqlId:").append(sqlId).append("\n");
            stringBuilder.append("|--parameter:").append(preview(parameter)).append("\n");
            stringBuilder.append("|--sql:").append(sql).append("\n");
        } catch (Exception e) {
            stringBuilder.append("|--sql print failed:").append(e).append("\n");
        }
        Object result = invocation.proceed();
        stringBuilder.append("|--result:").append(previewResult(result)).append("\n");
        stringBuilder.append("----------------------------\n");
        System.out.println(stringBuilder);
        return result;
    }

    /** Resolve the switch: explicit config wins; otherwise off for prod, on elsewhere */
    private boolean isPrintSqlEnabled() {
        Boolean enabled = printSqlEnabled;
        if (enabled != null) {
            return enabled;
        }
        synchronized (this) {
            if (printSqlEnabled != null) {
                return printSqlEnabled;
            }
            boolean result = resolvePrintSqlEnabled();
            printSqlEnabled = result;
            return result;
        }
    }

    private boolean resolvePrintSqlEnabled() {
        String configured = ApplicationContextHolder.getProperty(PRINT_SQL_ENABLED_KEY, null);
        if (configured != null && !configured.trim().isEmpty()) {
            return Boolean.parseBoolean(configured.trim());
        }
        return !hasProdProfile();
    }

    /** Prod detection: prefer the Spring profile, fall back to the container env var */
    private boolean hasProdProfile() {
        String profiles = ApplicationContextHolder.getProperty(PROFILES_ACTIVE_PROPERTY, null);
        if (profiles == null || profiles.trim().isEmpty()) {
            profiles = System.getenv(PROFILES_ACTIVE_ENV);
        }
        if (profiles == null || profiles.trim().isEmpty()) {
            return false;
        }
        for (String profile : profiles.split(",")) {
            if (PROFILE_PROD.equalsIgnoreCase(profile.trim())) {
                return true;
            }
        }
        return false;
    }

    /** Result preview: first few rows serialized with length truncation, plus total size */
    private String previewResult(Object result) {
        if (result == null) {
            return "null";
        }
        if (result instanceof Collection) {
            Collection<?> collection = (Collection<?>) result;
            StringBuilder builder = new StringBuilder();
            builder.append("size=").append(collection.size()).append(", samples=[");
            int index = 0;
            for (Object item : collection) {
                if (index >= PREVIEW_ROWS) {
                    builder.append("...");
                    break;
                }
                if (index > 0) {
                    builder.append(", ");
                }
                builder.append(preview(item));
                index++;
            }
            return builder.append("]").toString();
        }
        return preview(result);
    }

    /** Serialize to JSON with truncation; failures never break the main flow */
    private String preview(Object obj) {
        if (obj == null) {
            return "null";
        }
        try {
            return abbreviate(JSONUtil.toJsonStr(obj));
        } catch (Exception e) {
            return obj.getClass().getSimpleName() + "(json failed: " + e.getClass().getSimpleName() + ")";
        }
    }

    private String abbreviate(String str) {
        if (str == null || str.length() <= PREVIEW_MAX_LENGTH) {
            return str;
        }
        return str.substring(0, PREVIEW_MAX_LENGTH) + "...(total " + str.length() + " chars)";
    }

    /** Full node id + inlined SQL for a bound statement */
    public static String getSql(Configuration configuration, BoundSql boundSql, String sqlId) {
        String sql = showSql(configuration, boundSql);
        return ":" + sql;
    }

    /** Quote strings, format dates; handle both null and non-null parameters */
    private static String getParameterValue(Object obj) {
        String value;
        if (obj instanceof String) {
            value = "'" + obj + "'";
        } else if (obj instanceof Date) {
            DateFormat formatter = DateFormat.getDateTimeInstance(
                    DateFormat.DEFAULT, DateFormat.DEFAULT, Locale.CHINA);
            value = "'" + formatter.format(new Date()) + "'";
        } else {
            value = obj != null ? obj.toString() : "";
        }
        return value;
    }

    /** Replace {@code ?} placeholders with the bound parameter values */
    public static String showSql(Configuration configuration, BoundSql boundSql) {
        Object parameterObject = boundSql.getParameterObject();
        List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();
        String sql = boundSql.getSql().replaceAll("[\\s]+", " ");
        if (!CollectionUtils.isEmpty(parameterMappings) && parameterObject != null) {
            TypeHandlerRegistry typeHandlerRegistry = configuration.getTypeHandlerRegistry();
            if (typeHandlerRegistry.hasTypeHandler(parameterObject.getClass())) {
                sql = sql.replaceFirst("\\?", Matcher.quoteReplacement(getParameterValue(parameterObject)));
            } else {
                MetaObject metaObject = configuration.newMetaObject(parameterObject);
                for (ParameterMapping parameterMapping : parameterMappings) {
                    String propertyName = parameterMapping.getProperty();
                    if (metaObject.hasGetter(propertyName)) {
                        Object obj = metaObject.getValue(propertyName);
                        sql = sql.replaceFirst("\\?", Matcher.quoteReplacement(getParameterValue(obj)));
                    } else if (boundSql.hasAdditionalParameter(propertyName)) {
                        Object obj = boundSql.getAdditionalParameter(propertyName);
                        sql = sql.replaceFirst("\\?", Matcher.quoteReplacement(getParameterValue(obj)));
                    } else {
                        // Missing parameter: print a marker instead of silently shifting placeholders
                        sql = sql.replaceFirst("\\?", "MISSING");
                    }
                }
            }
        }
        return sql;
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) {
    }
}
