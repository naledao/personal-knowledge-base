package com.example.backend.config.nativeimage;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

/** 导入 GraalVM Native Image 运行期反射、动态代理与资源提示。 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(BackendNativeRuntimeHints.class)
public class BackendNativeConfiguration {
}
