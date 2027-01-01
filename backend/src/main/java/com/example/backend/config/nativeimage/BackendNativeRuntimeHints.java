package com.example.backend.config.nativeimage;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

/**
 * 为 GraalVM Native Image 注册本项目运行期所需的资源、动态代理与反射元数据：
 * <ul>
 *     <li>Classpath 资源：提示词模板、解答 Skill、Flyway 迁移脚本、内嵌前端静态资源、MySQL 错误消息。</li>
 *     <li>MyBatis / OGNL / PageHelper 动态代理及核心类反射。</li>
 *     <li>{@code com.example.backend} 下的全部业务类（含私有 Record、MyBatis Row、MCP/REST DTO），避免手写遗漏。</li>
 * </ul>
 */
public class BackendNativeRuntimeHints implements RuntimeHintsRegistrar {

    private static final MemberCategory[] FULL_REFLECTION = {
            MemberCategory.ACCESS_PUBLIC_FIELDS,
            MemberCategory.ACCESS_DECLARED_FIELDS,
            MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INVOKE_PUBLIC_METHODS,
            MemberCategory.INVOKE_DECLARED_METHODS
    };

    private static final String[] RESOURCE_PATTERNS = {
            "answer-skills/**",
            "prompts/**",
            "db/migration/**",
            "static/**",
            "logback-spring.xml",
            "application*.yaml",
            "application*.yml",
            "application*.properties",
            "com/mysql/cj/LocalizedErrorMessages.properties",
            "com/mysql/cj/util/TimeZoneMapping.properties",
            "com/mysql/cj/configurations/*.properties",
            "META-INF/services/org.flywaydb.core.extensibility.Plugin",
            "META-INF/maven/redis.clients/jedis/pom.properties",
            "org/apache/ibatis/**"
    };

    private static final String[] MYBATIS_AND_PAGEHELPER_CLASSES = {
            // MyBatis 核心、缓存、日志、事务、执行器、VFS、动态 SQL / OGNL
            "org.apache.ibatis.session.Configuration",
            "org.apache.ibatis.session.Configuration$StrictMap",
            "org.apache.ibatis.session.SqlSession",
            "org.apache.ibatis.session.SqlSessionFactory",
            "org.apache.ibatis.session.defaults.DefaultSqlSession",
            "org.apache.ibatis.session.defaults.DefaultSqlSessionFactory",
            "org.apache.ibatis.scripting.xmltags.XMLLanguageDriver",
            "org.apache.ibatis.scripting.defaults.RawLanguageDriver",
            "org.apache.ibatis.scripting.xmltags.DynamicContext",
            "org.apache.ibatis.scripting.xmltags.DynamicContext$ContextMap",
            "org.apache.ibatis.scripting.xmltags.DynamicContext$ContextAccessor",
            "org.apache.ibatis.binding.MapperMethod$ParamMap",
            "org.apache.ibatis.logging.slf4j.Slf4jImpl",
            "org.apache.ibatis.logging.jdk14.Jdk14LoggingImpl",
            "org.apache.ibatis.logging.stdout.StdOutImpl",
            "org.apache.ibatis.logging.nologging.NoLoggingImpl",
            "org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory",
            "org.apache.ibatis.transaction.managed.ManagedTransactionFactory",
            "org.apache.ibatis.cache.impl.PerpetualCache",
            "org.apache.ibatis.cache.decorators.LruCache",
            "org.apache.ibatis.cache.decorators.LoggingCache",
            "org.apache.ibatis.cache.decorators.SynchronizedCache",
            "org.apache.ibatis.cache.decorators.SerializedCache",
            "org.apache.ibatis.cache.decorators.BlockingCache",
            "org.apache.ibatis.cache.decorators.FifoCache",
            "org.apache.ibatis.cache.decorators.SoftCache",
            "org.apache.ibatis.cache.decorators.WeakCache",
            "org.apache.ibatis.cache.decorators.ScheduledCache",
            "org.apache.ibatis.cache.decorators.TransactionalCache",
            "org.apache.ibatis.executor.BaseExecutor",
            "org.apache.ibatis.executor.SimpleExecutor",
            "org.apache.ibatis.executor.ReuseExecutor",
            "org.apache.ibatis.executor.BatchExecutor",
            "org.apache.ibatis.executor.CachingExecutor",
            "org.apache.ibatis.executor.keygen.Jdbc3KeyGenerator",
            "org.apache.ibatis.executor.keygen.NoKeyGenerator",
            "org.apache.ibatis.executor.keygen.SelectKeyGenerator",
            "org.apache.ibatis.io.DefaultVFS",
            "org.apache.ibatis.io.JBoss6VFS",
            "org.apache.ibatis.reflection.DefaultReflectorFactory",
            "org.apache.ibatis.reflection.factory.DefaultObjectFactory",
            "org.apache.ibatis.reflection.wrapper.DefaultObjectWrapperFactory",
            "org.apache.ibatis.executor.loader.javassist.JavassistProxyFactory",
            "org.apache.ibatis.javassist.util.proxy.ProxyFactory",
            "org.apache.ibatis.ognl.OgnlRuntime",
            "org.apache.ibatis.ognl.OgnlOps",
            "org.apache.ibatis.ognl.DefaultMemberAccess",
            "org.apache.ibatis.ognl.DefaultClassResolver",
            "org.apache.ibatis.ognl.DefaultTypeConverter",
            "org.apache.ibatis.ognl.ObjectPropertyAccessor",
            "org.apache.ibatis.ognl.MapPropertyAccessor",
            "org.apache.ibatis.ognl.ListPropertyAccessor",
            "org.apache.ibatis.ognl.SetPropertyAccessor",
            "org.apache.ibatis.ognl.IteratorPropertyAccessor",
            "org.apache.ibatis.ognl.ArrayPropertyAccessor",
            "org.apache.ibatis.mapping.BoundSql",
            "org.apache.ibatis.mapping.MappedStatement",
            "org.apache.ibatis.mapping.ParameterMap",
            "org.apache.ibatis.mapping.ResultMap",
            "org.mybatis.spring.SqlSessionFactoryBean",
            "org.mybatis.spring.SqlSessionTemplate",
            "org.mybatis.spring.mapper.MapperFactoryBean",
            "org.mybatis.spring.transaction.SpringManagedTransactionFactory",
            "org.mybatis.spring.boot.autoconfigure.SpringBootVFS",
            // PageHelper 分页插件及 MySQL 方言
            "com.github.pagehelper.PageHelper",
            "com.github.pagehelper.PageInterceptor",
            "com.github.pagehelper.Page",
            "com.github.pagehelper.PageInfo",
            "com.github.pagehelper.PageSerializable",
            "com.github.pagehelper.PageRowBounds",
            "com.github.pagehelper.PageProperties",
            "com.github.pagehelper.page.PageAutoDialect",
            "com.github.pagehelper.page.PageParams",
            "com.github.pagehelper.page.PageBoundSqlInterceptors",
            "com.github.pagehelper.page.PageMethod",
            "com.github.pagehelper.dialect.AbstractDialect",
            "com.github.pagehelper.dialect.AbstractHelperDialect",
            "com.github.pagehelper.dialect.AbstractRowBoundsDialect",
            "com.github.pagehelper.dialect.helper.MySqlDialect",
            "com.github.pagehelper.dialect.rowbounds.MySqlRowBoundsDialect",
            "com.github.pagehelper.dialect.auto.DefaultAutoDialect",
            "com.github.pagehelper.dialect.auto.DataSourceNegotiationAutoDialect",
            "com.github.pagehelper.dialect.auto.HikariAutoDialect",
            "com.github.pagehelper.dialect.replace.SimpleWithNolockReplaceSql",
            "com.github.pagehelper.dialect.replace.RegexWithNolockReplaceSql",
            "com.github.pagehelper.cache.SimpleCache",
            "com.github.pagehelper.cache.CacheFactory",
            "com.github.pagehelper.parser.defaults.DefaultCountSqlParser",
            "com.github.pagehelper.parser.defaults.DefaultOrderBySqlParser",
            "com.github.pagehelper.parser.defaults.DefaultSqlServerSqlParser",
            "com.github.pagehelper.util.MetaObjectWithReflectCache",
            "com.github.pagehelper.util.PageObjectUtil",
            "com.github.pagehelper.util.MSUtils",
            "com.github.pagehelper.util.ExecutorUtil",
            "com.github.pagehelper.autoconfigure.PageHelperProperties",
            "com.github.pagehelper.autoconfigure.PageHelperStandardProperties",
            // Tomcat 11 IntrospectionUtils 反射访问的协议/连接器/端点类（补齐 GraalVM 25 严格检查）
            "org.apache.coyote.AbstractProtocol",
            "org.apache.coyote.http11.AbstractHttp11Protocol",
            "org.apache.coyote.http11.Http11NioProtocol",
            "org.apache.coyote.http11.Http11Nio2Protocol",
            "org.apache.coyote.http2.Http2Protocol",
            "org.apache.tomcat.util.net.AbstractEndpoint",
            "org.apache.tomcat.util.net.NioEndpoint",
            "org.apache.tomcat.util.net.SSLHostConfig",
            "org.apache.tomcat.util.net.SSLHostConfigCertificate",
            "org.apache.catalina.connector.Connector",
            "org.apache.catalina.core.StandardServer",
            "org.apache.catalina.core.StandardService",
            "org.apache.catalina.core.StandardEngine",
            "org.apache.catalina.core.StandardHost",
            "org.apache.catalina.core.StandardContext",
            "org.apache.catalina.core.StandardWrapper",
            "org.apache.catalina.loader.WebappLoader",
            "org.apache.catalina.session.StandardManager",
            "org.apache.catalina.valves.ErrorReportValve",
            "org.apache.catalina.valves.RemoteIpValve",
            "org.apache.catalina.valves.AccessLogValve",
            // Jedis / Commons Pool2 / Flyway MySQL 插件
            "org.apache.commons.pool2.impl.DefaultEvictionPolicy",
            "org.flywaydb.database.mysql.MySQLDatabaseType",
            "org.flywaydb.database.mysql.mariadb.MariaDBDatabaseType",
            // Java 集合基类与不可变集合（供 MyBatis OGNL 遍历）
            "java.util.AbstractCollection",
            "java.util.AbstractList",
            "java.util.AbstractMap",
            "java.util.Map$Entry",
            "java.util.HashMap$Node",
            "java.util.ImmutableCollections$List12",
            "java.util.ImmutableCollections$ListN",
            "java.util.ImmutableCollections$Set12",
            "java.util.ImmutableCollections$SetN",
            "java.util.ImmutableCollections$Map1",
            "java.util.ImmutableCollections$MapN",
            "java.util.Collections$UnmodifiableRandomAccessList",
            "java.util.Collections$UnmodifiableList",
            "java.util.Collections$UnmodifiableSet",
            "java.util.Collections$UnmodifiableMap",
            "java.util.Collections$SingletonList",
            "java.util.Collections$SingletonSet",
            "java.util.Collections$SingletonMap",
            "java.util.Collections$EmptyList",
            "java.util.Collections$EmptySet",
            "java.util.Collections$EmptyMap",
            "java.util.Arrays$ArrayList"
    };

    private static final Class<?>[] JDK_COMMON_TYPES = {
            HashMap.class, LinkedHashMap.class, TreeMap.class, Map.class,
            ArrayList.class, LinkedList.class, List.class,
            HashSet.class, LinkedHashSet.class, TreeSet.class, Set.class,
            Collection.class, Collections.class, Arrays.class,
            String.class, Long.class, Integer.class, Double.class, Boolean.class, Number.class,
            Instant.class, LocalDate.class, LocalDateTime.class, OffsetDateTime.class, Timestamp.class
    };

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        ClassLoader effectiveLoader = classLoader != null ? classLoader : getClass().getClassLoader();

        for (String pattern : RESOURCE_PATTERNS) {
            hints.resources().registerPattern(pattern);
        }

        // MyBatis 插件拦截器（PageInterceptor）与 SqlSessionTemplate 使用 JDK 动态代理
        registerJdkProxyIfPresent(hints, effectiveLoader, "org.apache.ibatis.executor.Executor");
        registerJdkProxyIfPresent(hints, effectiveLoader, "org.apache.ibatis.executor.statement.StatementHandler");
        registerJdkProxyIfPresent(hints, effectiveLoader, "org.apache.ibatis.executor.parameter.ParameterHandler");
        registerJdkProxyIfPresent(hints, effectiveLoader, "org.apache.ibatis.executor.resultset.ResultSetHandler");
        registerJdkProxyIfPresent(hints, effectiveLoader, "org.apache.ibatis.session.SqlSession");

        for (Class<?> jdkType : JDK_COMMON_TYPES) {
            hints.reflection().registerType(jdkType, FULL_REFLECTION);
            hints.reflection().registerType(jdkType.arrayType());
        }

        for (String className : MYBATIS_AND_PAGEHELPER_CLASSES) {
            registerTypeIfPresent(hints, effectiveLoader, className);
        }

        registerPackageClasses(hints, effectiveLoader, "com/example/backend/", true);
        registerPackageClasses(hints, effectiveLoader, "io/modelcontextprotocol/spec/", false);
    }

    private static void registerJdkProxyIfPresent(RuntimeHints hints, ClassLoader classLoader, String interfaceName) {
        if (ClassUtils.isPresent(interfaceName, classLoader)) {
            hints.proxies().registerJdkProxy(TypeReference.of(interfaceName));
        }
    }

    private static void registerTypeIfPresent(RuntimeHints hints, ClassLoader classLoader, String className) {
        try {
            Class<?> clazz = ClassUtils.forName(className, classLoader);
            hints.reflection().registerType(clazz, FULL_REFLECTION);
            if (!clazz.isPrimitive()) {
                hints.reflection().registerType(clazz.arrayType());
            }
        } catch (ClassNotFoundException | LinkageError ignored) {
            // 可选依赖不存在时跳过
        }
    }

    private static void registerPackageClasses(
            RuntimeHints hints,
            ClassLoader classLoader,
            String basePath,
            boolean skipNativeImagePackage) {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver(classLoader);
        try {
            Resource[] resources = resolver.getResources("classpath*:" + basePath + "**/*.class");
            for (Resource resource : resources) {
                String path = resource.getURL().toString();
                int idx = path.indexOf(basePath);
                if (idx < 0 || !path.endsWith(".class")) {
                    continue;
                }
                String className = path.substring(idx, path.length() - ".class".length()).replace('/', '.');
                if ((skipNativeImagePackage && className.startsWith("com.example.backend.config.nativeimage."))
                        || className.endsWith("package-info")) {
                    continue;
                }
                registerTypeIfPresent(hints, classLoader, className);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("扫描 " + basePath + " 类以注册 Native Image 反射元数据失败", ex);
        }
    }
}
