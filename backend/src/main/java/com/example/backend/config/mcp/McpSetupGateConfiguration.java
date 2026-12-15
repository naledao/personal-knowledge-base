package com.example.backend.config.mcp;

import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import com.example.backend.knowledge.setup.interfaces.mcp.McpSetupTools;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 在 SDK 的实际回调处统一执行首次设置门禁，不依赖请求正文解析或 AI 自律。 */
@Configuration(proxyBeanMethods = false)
public class McpSetupGateConfiguration {
    @Bean
    static BeanPostProcessor mcpSetupGate(ObjectProvider<McpSetupRepository> repositories) {
        return new Gate(repositories);
    }

    private static final class Gate implements BeanPostProcessor {
        private static final Logger LOG = LoggerFactory.getLogger(Gate.class);
        private final ObjectProvider<McpSetupRepository> repositories;

        private Gate(ObjectProvider<McpSetupRepository> repositories) {
            this.repositories = repositories;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
            // Spring AI 将工具和提示词以 List 注册；也处理单独注册的规格对象。
            if (bean instanceof List<?> list && list.stream().anyMatch(Gate::supported)) {
                return list.stream().map(this::wrap).toList();
            }
            return wrap(bean);
        }

        private static boolean supported(Object spec) {
            return spec instanceof McpServerFeatures.SyncToolSpecification
                    || spec instanceof McpServerFeatures.AsyncToolSpecification
                    || spec instanceof McpStatelessServerFeatures.SyncToolSpecification
                    || spec instanceof McpStatelessServerFeatures.AsyncToolSpecification
                    || spec instanceof McpServerFeatures.SyncPromptSpecification
                    || spec instanceof McpServerFeatures.AsyncPromptSpecification
                    || spec instanceof McpStatelessServerFeatures.SyncPromptSpecification
                    || spec instanceof McpStatelessServerFeatures.AsyncPromptSpecification;
        }

        private Object wrap(Object spec) {
            if (spec instanceof McpServerFeatures.SyncToolSpecification tool && guarded(tool.tool().name())) {
                return new McpServerFeatures.SyncToolSpecification(tool.tool(),
                        (ctx, req) -> denial().map(Gate::blocked).orElseGet(() -> tool.callHandler().apply(ctx, req)));
            }
            if (spec instanceof McpStatelessServerFeatures.SyncToolSpecification tool && guarded(tool.tool().name())) {
                return new McpStatelessServerFeatures.SyncToolSpecification(tool.tool(),
                        (ctx, req) -> denial().map(Gate::blocked).orElseGet(() -> tool.callHandler().apply(ctx, req)));
            }
            if (spec instanceof McpServerFeatures.AsyncToolSpecification tool && guarded(tool.tool().name())) {
                return new McpServerFeatures.AsyncToolSpecification(tool.tool(), (ctx, req) -> asyncDenial()
                        .flatMap(d -> d.map(reason -> Mono.just(blocked(reason))).orElseGet(() -> tool.callHandler().apply(ctx, req))));
            }
            if (spec instanceof McpStatelessServerFeatures.AsyncToolSpecification tool && guarded(tool.tool().name())) {
                return new McpStatelessServerFeatures.AsyncToolSpecification(tool.tool(), (ctx, req) -> asyncDenial()
                        .flatMap(d -> d.map(reason -> Mono.just(blocked(reason))).orElseGet(() -> tool.callHandler().apply(ctx, req))));
            }
            if (spec instanceof McpServerFeatures.SyncPromptSpecification prompt) {
                return new McpServerFeatures.SyncPromptSpecification(prompt.prompt(), (ctx, req) -> {
                    requireSetup();
                    return prompt.promptHandler().apply(ctx, req);
                });
            }
            if (spec instanceof McpStatelessServerFeatures.SyncPromptSpecification prompt) {
                return new McpStatelessServerFeatures.SyncPromptSpecification(prompt.prompt(), (ctx, req) -> {
                    requireSetup();
                    return prompt.promptHandler().apply(ctx, req);
                });
            }
            if (spec instanceof McpServerFeatures.AsyncPromptSpecification prompt) {
                return new McpServerFeatures.AsyncPromptSpecification(prompt.prompt(), (ctx, req) -> asyncDenial()
                        .flatMap(d -> d.isPresent() ? Mono.error(new McpError(new io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError(-32000, d.get(), null))) : prompt.promptHandler().apply(ctx, req)));
            }
            if (spec instanceof McpStatelessServerFeatures.AsyncPromptSpecification prompt) {
                return new McpStatelessServerFeatures.AsyncPromptSpecification(prompt.prompt(), (ctx, req) -> asyncDenial()
                        .flatMap(d -> d.isPresent() ? Mono.error(new McpError(new io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError(-32000, d.get(), null))) : prompt.promptHandler().apply(ctx, req)));
            }
            return spec;
        }

        private static boolean guarded(String name) {
            return !McpSetupTools.NAMES.contains(name);
        }

        private Optional<String> denial() {
            try {
                var state = repositories.getObject().read();
                if (state.schemaVersion() != 1) {
                    return Optional.of("SETUP_UNAVAILABLE: 不支持当前设置数据版本");
                }
                return state.completed() ? Optional.empty() : Optional.of(
                        "SETUP_REQUIRED: 请先调用 mcp_setup_status，并在用户确认后完成知识库设置");
            } catch (RuntimeException ex) {
                LOG.warn("无法检查知识库 MCP 的设置状态", ex);
                return Optional.of("SETUP_UNAVAILABLE: 设置状态暂不可用，请稍后再试");
            }
        }

        private Mono<Optional<String>> asyncDenial() {
            return Mono.fromCallable(this::denial).subscribeOn(Schedulers.boundedElastic());
        }

        private void requireSetup() {
            denial().ifPresent(reason -> { throw new McpError(new io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError(-32000, reason, null)); });
        }

        private static McpError promptError(String reason) {
            return new McpError(new io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError(-32000, reason, null));
        }

        private static CallToolResult blocked(String reason) {
            return CallToolResult.builder().isError(true).addTextContent(reason).build();
        }
    }
}
