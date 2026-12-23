package com.example.backend.config.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** 验证已下线的旧设置接口仍执行密钥鉴权，避免旧客户端误清除有效密钥。 */
@SpringJUnitConfig(McpLegacySetupSecurityTests.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = "mcp.auth.api-key=test-secret")
class McpLegacySetupSecurityTests {
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(McpSecurityConfig.class)
    static class Config { }

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private FilterChainProxy securityFilter;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();
    }

    @Test
    void legacyPathsRequireKeyButReturnNotFoundForValidKey() throws Exception {
        for (String path : new String[] {"/api/mcp-setup", "/api/mcp-setup/post-quiz-action", "/api/mcp-setup/quiz-phrasing-preference"}) {
            mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret"))
                    .andExpect(status().isNotFound());
            mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer wrong-secret"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(path).servletPath(path)).andExpect(status().isUnauthorized());
        }
    }
}
