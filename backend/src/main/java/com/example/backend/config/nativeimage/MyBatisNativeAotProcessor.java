package com.example.backend.config.nativeimage;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.mybatis.spring.mapper.MapperScannerConfigurer;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.beans.PropertyValue;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.config.ConstructorArgumentValues;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.core.ResolvableType;
import org.springframework.util.ClassUtils;

/**
 * 为 Spring AOT 和 GraalVM Native Image 补全 MyBatis {@link MapperFactoryBean} 的泛型目标类型、
 * 无参构造 + 属性注入定义、JDK 动态代理及方法签名相关类型的反射元数据。
 */
public class MyBatisNativeAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final MemberCategory[] FULL_REFLECTION = {
            MemberCategory.ACCESS_PUBLIC_FIELDS,
            MemberCategory.ACCESS_DECLARED_FIELDS,
            MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INVOKE_PUBLIC_METHODS,
            MemberCategory.INVOKE_DECLARED_METHODS
    };

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        ClassLoader classLoader = beanFactory.getBeanClassLoader();
        Set<Class<?>> mapperInterfaces = new LinkedHashSet<>();
        List<String> scannerBeanNames = new ArrayList<>();

        for (String beanName : beanFactory.getBeanDefinitionNames()) {
            BeanDefinition bd = beanFactory.getBeanDefinition(beanName);
            if (isMapperScannerConfigurer(bd)) {
                scannerBeanNames.add(beanName);
                continue;
            }
            if (!isMapperFactoryBean(bd)) {
                continue;
            }
            Class<?> mapperInterface = resolveMapperInterface(bd, classLoader);
            if (mapperInterface == null || !mapperInterface.isInterface()) {
                continue;
            }
            normalizeMapperBeanDefinition(beanFactory, beanName, bd, mapperInterface);
            mapperInterfaces.add(mapperInterface);
        }

        // MapperScannerConfigurer 已在构建期完成扫描，不能在 AOT 运行期再次扫描导致重复注册冲突。
        if (beanFactory instanceof BeanDefinitionRegistry registry) {
            for (String scannerBeanName : scannerBeanNames) {
                registry.removeBeanDefinition(scannerBeanName);
            }
        }

        if (mapperInterfaces.isEmpty()) {
            return null;
        }

        return (generationContext, beanFactoryInitializationCode) -> {
            RuntimeHints hints = generationContext.getRuntimeHints();
            Set<Class<?>> reflectedTypes = new LinkedHashSet<>();
            for (Class<?> mapperInterface : mapperInterfaces) {
                hints.proxies().registerJdkProxy(mapperInterface);
                reflectedTypes.add(mapperInterface);
                for (Method method : mapperInterface.getMethods()) {
                    collectTypes(method.getGenericReturnType(), reflectedTypes);
                    for (Type paramType : method.getGenericParameterTypes()) {
                        collectTypes(paramType, reflectedTypes);
                    }
                }
            }
            for (Class<?> type : reflectedTypes) {
                if (!type.isPrimitive()) {
                    hints.reflection().registerType(type, FULL_REFLECTION);
                    hints.reflection().registerType(type.arrayType());
                }
            }
        };
    }

    /**
     * 将 ScannedGenericBeanDefinition 替换为带泛型 targetType 的 RootBeanDefinition，
     * 并改用无参构造 + mapperInterface 属性注入，避免 Spring AOT 对 Class<?> 构造参数尝试自动装配。
     */
    private static void normalizeMapperBeanDefinition(
            ConfigurableListableBeanFactory beanFactory,
            String beanName,
            BeanDefinition original,
            Class<?> mapperInterface) {
        RootBeanDefinition normalized = new RootBeanDefinition(MapperFactoryBean.class);
        normalized.overrideFrom(original);
        normalized.setBeanClass(MapperFactoryBean.class);
        normalized.setTargetType(ResolvableType.forClassWithGenerics(MapperFactoryBean.class, mapperInterface));
        normalized.setAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE, mapperInterface);
        normalized.getConstructorArgumentValues().clear();
        normalized.getPropertyValues().add("mapperInterface", mapperInterface);

        if (beanFactory instanceof BeanDefinitionRegistry registry) {
            registry.removeBeanDefinition(beanName);
            registry.registerBeanDefinition(beanName, normalized);
        } else if (original instanceof RootBeanDefinition rbd) {
            rbd.setTargetType(ResolvableType.forClassWithGenerics(MapperFactoryBean.class, mapperInterface));
            rbd.setAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE, mapperInterface);
            rbd.getConstructorArgumentValues().clear();
            rbd.getPropertyValues().add("mapperInterface", mapperInterface);
        }
    }

    private static boolean isMapperScannerConfigurer(BeanDefinition bd) {
        if (MapperScannerConfigurer.class.getName().equals(bd.getBeanClassName())) {
            return true;
        }
        return bd instanceof AbstractBeanDefinition abd
                && abd.hasBeanClass()
                && MapperScannerConfigurer.class.isAssignableFrom(abd.getBeanClass());
    }

    private static boolean isMapperFactoryBean(BeanDefinition bd) {
        if (MapperFactoryBean.class.getName().equals(bd.getBeanClassName())) {
            return true;
        }
        return bd instanceof AbstractBeanDefinition abd
                && abd.hasBeanClass()
                && MapperFactoryBean.class.isAssignableFrom(abd.getBeanClass());
    }

    private static Class<?> resolveMapperInterface(BeanDefinition bd, ClassLoader classLoader) {
        Object attr = bd.getAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE);
        Class<?> resolved = toClass(attr, classLoader);
        if (resolved != null) {
            return resolved;
        }

        PropertyValue pv = bd.getPropertyValues().getPropertyValue("mapperInterface");
        if (pv != null) {
            resolved = toClass(pv.getValue(), classLoader);
            if (resolved != null) {
                return resolved;
            }
        }

        ConstructorArgumentValues cav = bd.getConstructorArgumentValues();
        for (ConstructorArgumentValues.ValueHolder holder : cav.getIndexedArgumentValues().values()) {
            resolved = toClass(holder.getValue(), classLoader);
            if (resolved != null) {
                return resolved;
            }
        }
        for (ConstructorArgumentValues.ValueHolder holder : cav.getGenericArgumentValues()) {
            resolved = toClass(holder.getValue(), classLoader);
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    private static Class<?> toClass(Object candidate, ClassLoader classLoader) {
        if (candidate instanceof Class<?> clazz) {
            return clazz;
        }
        if (candidate instanceof ResolvableType resolvableType) {
            return resolvableType.resolve();
        }
        if (candidate instanceof String className && !className.isBlank()) {
            try {
                return ClassUtils.forName(className, classLoader);
            } catch (ClassNotFoundException | LinkageError ignored) {
                return null;
            }
        }
        return null;
    }

    private static void collectTypes(Type type, Set<Class<?>> collector) {
        if (type instanceof Class<?> clazz) {
            if (clazz.isArray()) {
                collectTypes(clazz.getComponentType(), collector);
            } else if (!clazz.isPrimitive()) {
                collector.add(clazz);
            }
        } else if (type instanceof ParameterizedType pt) {
            collectTypes(pt.getRawType(), collector);
            for (Type arg : pt.getActualTypeArguments()) {
                collectTypes(arg, collector);
            }
        } else if (type instanceof WildcardType wt) {
            for (Type bound : wt.getUpperBounds()) {
                collectTypes(bound, collector);
            }
            for (Type bound : wt.getLowerBounds()) {
                collectTypes(bound, collector);
            }
        } else if (type instanceof GenericArrayType gat) {
            collectTypes(gat.getGenericComponentType(), collector);
        }
    }
}
