package com.example.backend.config.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** 验证 favicon.svg 仅对 GET 放行，以及坚果云文件下载接口仍受 MCP_AGENT API Key 鉴权保护。 */
@SpringJUnitConfig(JianguoyunAndStaticSecurityTests.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = "mcp.auth.api-key=test-secret")
class JianguoyunAndStaticSecurityTests {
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
    void permitsGetFaviconSvgOnlyWithoutApiKey() throws Exception {
        // 最小 MVC 测试上下文无静态资源处理器，通过安全链后由 DispatcherServlet 返回 404 而非 401/403
        mvc.perform(get("/favicon.svg").servletPath("/favicon.svg"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/favicon.svg").servletPath("/favicon.svg"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void downloadEndpointRequiresValidApiKey() throws Exception {
        String path = "/api/jianguoyun/files/download";
        mvc.perform(get(path).servletPath(path).param("path", "backups/database/demo.sql"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer wrong").param("path", "backups/database/demo.sql"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret").param("path", "backups/database/demo.sql"))
                .andExpect(status().isNotFound());
    }
}
