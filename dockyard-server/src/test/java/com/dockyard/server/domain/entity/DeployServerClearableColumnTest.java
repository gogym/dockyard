package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * updateById mapping guard for the columns whose "cleared" state is meaningful (proxy, env assignment):
 * clearing arrives as a null field, and MyBatis-Plus drops null fields from the SET clause under the
 * default NOT_NULL strategy - the saved value would silently stay in the row and keep being applied
 * (git/JGit would still route through a proxy the user just removed). Those columns must be written
 * unconditionally, while ordinary columns keep the skip-null behaviour
 */
class DeployServerClearableColumnTest {

    private static TableInfo tableInfo;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = GlobalConfigUtils.defaults();
        globalConfig.setDbConfig(new GlobalConfig.DbConfig());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        tableInfo = TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), DeployServer.class);
    }

    /** The SET fragment updateById emits for one property: {@code <if ...>} wraps it when nulls are skipped */
    private String updateSetFragment(String property) {
        TableFieldInfo field = tableInfo.getFieldList().stream()
                .filter(f -> property.equals(f.getProperty()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("field not mapped: " + property));
        return field.getSqlSet(false, "et.");
    }

    @Test
    void clearedProxyIsStillWritten() {
        String set = updateSetFragment("gitProxy");

        assertTrue(set.contains("git_proxy=#{et.gitProxy}"), set);
        assertTrue(!set.contains("<if"), "the proxy column must not be null-guarded in UPDATE: " + set);
    }

    /** Un-assigning a server from its environment is submitted the same way (null envId) */
    @Test
    void clearedEnvAssignmentIsStillWritten() {
        String set = updateSetFragment("envId");

        assertTrue(set.contains("env_id=#{et.envId}"), set);
        assertTrue(!set.contains("<if"), "envId must not be null-guarded in UPDATE: " + set);
    }

    /** Control case: an ordinary nullable column keeps the default skip-null behaviour */
    @Test
    void otherNullableColumnsStillSkipNulls() {
        String set = updateSetFragment("remark");

        assertNotNull(set);
        assertTrue(set.contains("<if"), "remark is expected to keep the skip-null guard: " + set);
    }
}
