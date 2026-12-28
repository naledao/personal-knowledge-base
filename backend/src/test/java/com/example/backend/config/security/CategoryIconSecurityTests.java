package com.example.backend.config.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** 验证分类自定义图标 PUT/DELETE 接口均要求有效的 MCP_AGENT API Key。 */
@SpringJUnitConfig(CategoryIconSecurityTests.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = "mcp.auth.api-key=test-secret")
class CategoryIconSecurityTests {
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
    void putAndDeleteCategoryIconRequireValidApiKey() throws Exception {
        String path = "/api/categories/1/icon";
        mvc.perform(put(path).servletPath(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(path).servletPath(path).header("Authorization", "Bearer wrong").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(path).servletPath(path).header("Authorization", "Bearer test-secret").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());

        mvc.perform(delete(path).servletPath(path)).andExpect(status().isUnauthorized());
        mvc.perform(delete(path).servletPath(path).header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(delete(path).servletPath(path).header("Authorization", "Bearer test-secret")).andExpect(status().isNotFound());
    }
}