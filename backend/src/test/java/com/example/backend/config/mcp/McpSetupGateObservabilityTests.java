package com.example.backend.config.mcp;

import com.example.backend.shared.application.Observability;
import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class McpSetupGateObservabilityTests {
    @Test void setupToolResultIsObservedWithoutChangingGate() {
        var factory = new StaticListableBeanFactory();
        var observations = mock(Observability.class);
        factory.addBean("observations", observations);
        var gate = McpSetupGateConfiguration.mcpSetupGate(factory.getBeanProvider(McpSetupRepository.class), factory.getBeanProvider(Observability.class));
        var tool = McpSchema.Tool.builder().name("mcp_setup_status").description("test").build();
        var result = McpSchema.CallToolResult.builder().isError(true).addTextContent("test").build();
        var spec = new McpServerFeatures.SyncToolSpecification(tool, (ctx, req) -> result);
        var wrapped = (McpServerFeatures.SyncToolSpecification) gate.postProcessAfterInitialization(spec, "test");
        assertSame(result, wrapped.callHandler().apply(null, null));
        verify(observations).count("mcp_tool_total", 1, "tool", "mcp_setup_status", "outcome", "failure");
    }
}
