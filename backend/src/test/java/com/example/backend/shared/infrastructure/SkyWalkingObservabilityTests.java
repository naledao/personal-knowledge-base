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
    @Test void noAgentPreservesBusinessResultAndException() {
        var observations = new SkyWalkingObservability();
        assertEquals("ok", observations.measure("pkb/es/count", "es", "op", "count", () -> "ok"));
        var error = new IllegalStateException("business");
        assertSame(error, assertThrows(IllegalStateException.class, () -> observations.measure("pkb/es/count", "es", "op", "count", () -> { throw error; })));
    }
}
