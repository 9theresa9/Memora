package com.jianzhang.journal;

import com.jianzhang.journal.security.MySqlSecurityCenterTest;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.test.context.BootstrapUtils;
import org.springframework.test.context.cache.DefaultCacheAwareContextLoaderDelegate;
import org.springframework.test.context.cache.DefaultContextCache;
import org.springframework.test.context.support.DefaultTestContext;
import org.springframework.test.context.support.DirtiesContextTestExecutionListener;
import static org.assertj.core.api.Assertions.*;

/** Check the real MySQL classes' cleanup contract without requiring a MySQL server. */
class TestContextLifecycleTest {
    @ParameterizedTest(name="{0} releases its cached pool after the class")
    @ValueSource(classes={MySqlIntegrationTest.class, MySqlSnapshotTest.class,
        MySqlBackupManagementTest.class, MySqlExpectedAccountTest.class,
        MySqlSecurityCenterTest.class, MySqlMemoryApiTest.class, MySqlDraftApiTest.class})
    void releasesCachedContextAndPoolAfterClass(Class<?> testClass) throws Exception {
        var bootstrapper=BootstrapUtils.resolveTestContextBootstrapper(testClass);
        var configuration=bootstrapper.buildMergedContextConfiguration();
        var cleanup=bootstrapper.getTestExecutionListeners().stream()
            .filter(DirtiesContextTestExecutionListener.class::isInstance).toList();
        assertThat(cleanup).as("after-class cleanup listener for %s",testClass.getSimpleName()).hasSize(1);

        var cache=new DefaultContextCache();
        var delegate=new DefaultCacheAwareContextLoaderDelegate(cache);
        // Substitute only the database context; use the actual class metadata and cache key.
        try(var context=new GenericApplicationContext()) {
            context.registerBean("dataSource",HikariDataSource.class,()->{
                var pool=new HikariDataSource();
                pool.setJdbcUrl("jdbc:h2:mem:"+testClass.getSimpleName()+"_lifecycle");
                return pool;
            });
            context.refresh();
            var pool=context.getBean(HikariDataSource.class);
            try(var connection=pool.getConnection()) {
                assertThat(connection.isValid(1)).isTrue();
            }
            assertThat(cache.put(configuration, ignored -> context)).isSameAs(context);
            assertThat(pool.isClosed()).isFalse();

            cleanup.getFirst().afterTestClass(new DefaultTestContext(testClass,configuration,delegate));

            assertThat(pool.isClosed()).as("%s must release its database pool after the class",testClass.getSimpleName()).isTrue();
            assertThat(context.isActive()).isFalse();
            assertThat(cache.contains(configuration)).isFalse();
        }
    }
}
