package com.example.backend.config.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/** MCP 与个人知识库接口安全配置：无状态 API Key 鉴权。 */
@Configuration
public class McpSecurityConfig {
    @Bean
    SecurityFilterChain mcpSecurityFilterChain(HttpSecurity http,
            @Value("${mcp.auth.api-key}") String apiKey, org.springframework.beans.factory.ObjectProvider<com.example.backend.shared.application.Observability> observations) throws Exception {
        McpApiKeyAuthenticationFilter apiKeyFilter = new McpApiKeyAuthenticationFilter(apiKey); apiKeyFilter.setObservations(observations.getIfAvailable(() -> com.example.backend.shared.application.Observability.NOOP));
        http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/mcp", "/mcp/**").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.GET, "/api/app-updates/latest", "/api/app-updates/download").hasRole("MCP_AGENT")
                        .requestMatchers("/api/jianguoyun/**").hasRole("MCP_AGENT")
                        .requestMatchers("/api/study-profiles", "/api/study-profiles/**").hasRole("MCP_AGENT")
                        // 兼容旧客户端，避免已移除的接口触发清除 API Key。
                        .requestMatchers("/api/mcp-setup", "/api/mcp-setup/**").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.GET, "/api/categories", "/api/categories/**", "/api/topics", "/api/topics/**", "/api/questions", "/api/questions/**", "/api/tags", "/api/search", "/api/search/hot-keywords").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.PUT, "/api/categories/*/icon").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.DELETE, "/api/categories/*/icon").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.POST, "/api/search/import-history").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.GET, "/api/search/import-history/status").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.PATCH, "/api/questions/*/star", "/api/questions/*/pin", "/api/knowledge/questions/*/star", "/api/knowledge/questions/*/pin").hasRole("MCP_AGENT")
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/favicon.ico", "/favicon.svg", "/assets/**", "/categories/**", "/topics/**", "/questions/**", "/entries/**", "/search", "/api-key", "/jianguoyun", "/database-backup", "/study-profiles").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(
                        (request, response, exception) -> response.sendError(HttpStatus.UNAUTHORIZED.value())))
                .addFilterBefore(apiKeyFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
