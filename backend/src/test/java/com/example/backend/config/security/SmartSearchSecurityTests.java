package com.example.backend.config.security;

import com.example.backend.knowledge.search.application.*;
import com.example.backend.knowledge.search.interfaces.rest.KnowledgeSearchController;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(SmartSearchSecurityTests.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = "mcp.auth.api-key=test-secret")
class SmartSearchSecurityTests {
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({McpSecurityConfig.class, KnowledgeSearchController.class})
    static class Config {
        @Bean KnowledgeSearchService knowledge() { return mock(KnowledgeSearchService.class); }
        @Bean HotSearchKeywordService hot() { return mock(HotSearchKeywordService.class); }
        @Bean SmartSearchService smart() { return mock(SmartSearchService.class); }
    }
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy securityFilter;
    @Autowired SmartSearchService smart;
    @Autowired HotSearchKeywordService hot;
    @Autowired KnowledgeSearchService knowledge;

    @Test void smartRequiresApiKeyAndIgnoresTypeWithoutRecordingHotWords() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();
        String path = "/api/search";
        mvc.perform(get(path).servletPath(path).param("q", "Redis").param("mode", "smart"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath(path).param("q", "Redis").param("mode", "smart")
                .header("Authorization", "Bearer wrong-secret")).andExpect(status().isUnauthorized());
        verifyNoInteractions(smart);
        when(smart.search("Redis", null, null, null, 1, 10)).thenReturn(new KnowledgeSearchResult(
                "Redis", "smart", List.of("redis"), "question", 1, 10, 0, 1,
                new KnowledgeSearchResult.Counts(0, 0, 0, 0), false, List.of(), "hybrid"));
        mvc.perform(get(path).servletPath(path).param("q", "Redis").param("mode", "smart").param("type", "category")
                .header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.engine").value("hybrid"))
                .andExpect(jsonPath("$.type").value("question"));
        verify(smart).search("Redis", null, null, null, 1, 10);
        verifyNoInteractions(hot, knowledge);
    }
}