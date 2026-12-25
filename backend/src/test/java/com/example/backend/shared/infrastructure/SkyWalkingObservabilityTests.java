package com.example.backend.shared.infrastructure;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkyWalkingObservabilityTests {
    @Test void onlyFixedDimensionsAreAccepted() {
        assertTrue(SkyWalkingObservability.valid("embedding_total", "kind", "query", "outcome", "success"));
        assertFalse(SkyWalkingObservability.valid("embedding_total", "kind", "private query", "outcome", "success"));
        assertFalse(SkyWalkingObservability.valid("unknown_metric"));
        assertFalse(SkyWalkingObservability.valid("cache_filtered_total", "id", "123"));
        assertFalse(SkyWalkingObservability.valid("mcp_tool_total", "tool", "arbitrary", "outcome", "success"));
    }
    @Test void unknownMcpToolsShareOtherMetricWithoutLeakingNames() {
        var observations = new SkyWalkingObservability();
        var tags = new String[]{"tool", "unregistered_private_tool", "outcome", "success"};
        observations.count("mcp_tool_total", 1, tags);
        observations.histogram("mcp_tool_duration_ms", 10, tags);
        observations.count("mcp_tool_total", 1, "tool", "another_unknown", "outcome", "success");
        observations.histogram("mcp_tool_duration_ms", 20, "tool", "another_unknown", "outcome", "success");
        observations.count("mcp_tool_total", 1, "tool", "search_knowledge", "outcome", "success");
        observations.histogram("mcp_tool_duration_ms", 10, "tool", "search_knowledge", "outcome", "success");
        assertEquals("unregistered_private_tool", tags[1]);
        assertEquals(java.util.Set.of(
                java.util.List.of("mcp_tool_total", "tool", "other", "outcome", "success"),
                java.util.List.of("mcp_tool_total", "tool", "search_knowledge", "outcome", "success")),
                ((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(observations, "counters")).keySet());
        assertEquals(java.util.Set.of(
                java.util.List.of("mcp_tool_duration_ms", "tool", "other", "outcome", "success"),
                java.util.List.of("mcp_tool_duration_ms", "tool", "search_knowledge", "outcome", "success")),
                ((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(observations, "histograms")).keySet());
    }
    @Test void countersUseRateModeForFirstAndSparseEvents() {
        var observations = new SkyWalkingObservability();
        try (var factory = org.mockito.Mockito.mockStatic(org.apache.skywalking.apm.toolkit.meter.MeterFactory.class)) {
            var builder = org.mockito.Mockito.mock(org.apache.skywalking.apm.toolkit.meter.Counter.Builder.class, org.mockito.Mockito.RETURNS_SELF);
            var counter = org.mockito.Mockito.mock(org.apache.skywalking.apm.toolkit.meter.Counter.class);
            factory.when(() -> org.apache.skywalking.apm.toolkit.meter.MeterFactory.counter("pkb_auth_failure_total")).thenReturn(builder);
            org.mockito.Mockito.when(builder.build()).thenReturn(counter);
            observations.count("auth_failure_total", 1, "channel", "mcp");
            observations.count("auth_failure_total", 1, "channel", "mcp");
            org.mockito.Mockito.verify(builder).mode(org.apache.skywalking.apm.toolkit.meter.Counter.Mode.RATE);
            org.mockito.Mockito.verify(builder).tag("channel", "mcp");
            org.mockito.Mockito.verify(builder).build();
            org.mockito.Mockito.verify(counter, org.mockito.Mockito.times(2)).increment(1d);
        }
    }
    @Test void noAgentPreservesBusinessResultAndException() {
        var observations = new SkyWalkingObservability();
        assertEquals("ok", observations.measure("pkb/es/count", "es", "op", "count", () -> "ok"));
        var error = new IllegalStateException("business");
        assertSame(error, assertThrows(IllegalStateException.class, () -> observations.measure("pkb/es/count", "es", "op", "count", () -> { throw error; })));
    }
}
