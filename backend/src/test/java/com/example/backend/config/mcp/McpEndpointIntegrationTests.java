package com.example.backend.config.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

/** 验证 MCP 在 STATELESS 与 STREAMABLE 两种模式下均不会在 GET /mcp 阻塞，并可完成完整握手。 */
@EnabledIfEnvironmentVariable(named = "MCP_SETUP_TEST_JDBC_URL",
        matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost):[0-9]+/mcp_setup_test(\\?.*)?")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=${MCP_SETUP_TEST_JDBC_URL}",
        "spring.datasource.username=root",
        "spring.datasource.password=${MCP_SETUP_TEST_PASSWORD}",
        "spring.flyway.enabled=true",
        "mcp.auth.api-key=setup-endpoint-test-only"})
class McpEndpointIntegrationTests {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .build();

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private JdbcTemplate jdbc;

    @LocalServerPort
    private int port;

    @Value("${mcp.auth.api-key}")
    private String apiKey;

    @Nested
    @TestPropertySource(properties = "spring.ai.mcp.server.protocol=STATELESS")
    class StatelessProtocolTests {
        @Test
        void handshakeAndGetMethodNotAllowedSucceedWithoutBlocking() throws Exception {
            jdbc.update("UPDATE knowledge_mcp_setup SET revision=0, active_revision=NULL, draft_json=NULL, "
                    + "committed_draft_revision=NULL, committed_request_id=NULL, completed_at=NULL, answer_skill_code='eli5', answer_mode='standard', answer_prompt=NULL, organize_preference=NULL");
            verifyMcpHandshake(port, apiKey, false);
        }
    }

    @Nested
    @TestPropertySource(properties = "spring.ai.mcp.server.protocol=STREAMABLE")
    class StreamableProtocolTests {
        @Test
        void handshakeAndGetMethodNotAllowedSucceedWithoutBlocking() throws Exception {
            jdbc.update("UPDATE knowledge_mcp_setup SET revision=0, active_revision=NULL, draft_json=NULL, "
                    + "committed_draft_revision=NULL, committed_request_id=NULL, completed_at=NULL, answer_skill_code='eli5', answer_mode='standard', answer_prompt=NULL, organize_preference=NULL");
            verifyMcpHandshake(port, apiKey, true);
        }
    }

    /** 模拟真实 MCP 客户端顺序校验 401、initialize、GET /mcp、notifications/initialized 与列表查询。 */
    private void verifyMcpHandshake(int port, String apiKey, boolean expectSessionId) throws Exception {
        URI mcpUri = URI.create("http://127.0.0.1:" + port + "/mcp");
        String authHeader = "Bearer " + apiKey;

        HttpResponse<String> unauthorizedGet = HTTP_CLIENT.send(
                HttpRequest.newBuilder(mcpUri)
                        .timeout(REQUEST_TIMEOUT)
                        .header(HttpHeaders.ACCEPT, "text/event-stream")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(unauthorizedGet.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());

        String initializeBody = """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"integration-test","version":"1.0"}}}
                """;
        HttpResponse<String> initResponse = postMcp(mcpUri, authHeader, null, initializeBody);
        assertThat(initResponse.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(initResponse.body()).contains("knowledge-mcp", "get_knowledge_organize_rules");

        String sessionId = initResponse.headers().firstValue("Mcp-Session-Id").orElse(null);
        if (expectSessionId) {
            assertThat(sessionId).isNotBlank();
        } else {
            assertThat(sessionId).isNull();
        }

        HttpRequest.Builder getBuilder = HttpRequest.newBuilder(mcpUri)
                .timeout(REQUEST_TIMEOUT)
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .header(HttpHeaders.ACCEPT, "text/event-stream")
                .GET();
        if (sessionId != null) {
            getBuilder.header("Mcp-Session-Id", sessionId);
        }
        HttpResponse<String> getResponse = HTTP_CLIENT.send(getBuilder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(getResponse.statusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());

        HttpResponse<String> initializedResponse = postMcp(
                mcpUri,
                authHeader,
                sessionId,
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\",\"params\":{}}");
        assertThat(initializedResponse.statusCode()).isEqualTo(HttpStatus.ACCEPTED.value());

        HttpResponse<String> toolsResponse = postMcp(
                mcpUri,
                authHeader,
                sessionId,
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}");
        assertThat(toolsResponse.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(toolsResponse.body()).contains("list_knowledge_categories", "get_knowledge_organize_rules", "prepare_quiz_question", "get_answer_explain_rules", "list_study_profiles", "get_study_profile", "save_study_profile", "set_default_study_profile");

        HttpResponse<String> promptsResponse = postMcp(
                mcpUri,
                authHeader,
                sessionId,
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"prompts/list\",\"params\":{}}");
        assertThat(promptsResponse.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(promptsResponse.body()).contains("organize_knowledge", "quiz_question", "explain_answer");

        // 工具发现保持稳定；即使直接调用已发现的业务工具，也不能绕过门禁。
        JsonNode listedTools = json(toolsResponse).path("result").path("tools");
        assertThat(listedTools.isArray()).isTrue();
        for (JsonNode tool : listedTools) {
            String name = tool.path("name").asText();
            if (!name.startsWith("mcp_setup_")) {
                JsonNode denied = tool(mcpUri, authHeader, sessionId, name, "{}");
                assertThat(denied.path("isError").asBoolean()).as(name).isTrue();
                // SDK 会先拒绝缺少必填参数的请求；可以执行的请求由设置门禁拒绝。
                assertThat(denied.path("content").get(0).path("text").asText())
                        .as(name).containsAnyOf("SETUP_REQUIRED", "input validation failed");
            }
        }
        JsonNode deniedValidWrite = tool(mcpUri, authHeader, sessionId, "create_knowledge_category",
                """
                {"name":"BLOCKED_CATEGORY"}
                """);
        assertThat(deniedValidWrite.path("isError").asBoolean()).isTrue();
        assertThat(deniedValidWrite.toString()).contains("SETUP_REQUIRED");
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("SETUP_REQUIRED");
        JsonNode deniedPrompt = json(postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":20,"method":"prompts/get","params":{"name":"explain_answer","arguments":{}}}
                """));
        assertThat(deniedPrompt.path("error").path("message").asText()).contains("SETUP_REQUIRED");

        JsonNode status = payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_status", "{}"));
        assertThat(status.path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(status.path("fields").size()).isEqualTo(10);
        assertThat(status.path("fields").toString()).contains("organizePreference", "独立追问单独成条");
        assertThat(status.path("availableAnswerSkills").toString()).contains("eli5", "structured");
        JsonNode draft = payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_save_step",
                """
                {"expectedRevision":0,"field":"profileCode","operation":"use_current"}
                """));
        assertThat(draft.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(draft.path("setupCompleted").asBoolean()).isFalse();
        assertThat(payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_status", "{}"))
                .path("revision").asLong()).isEqualTo(1);
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}")
                .path("isError").asBoolean()).isTrue();

        String finish = """
                {"expectedRevision":1,"requestId":"first-setup"}
                """;
        JsonNode completed = payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_finish", finish));
        assertThat(completed.path("setupCompleted").asBoolean()).isTrue();
        assertThat(payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_finish", finish)))
                .isEqualTo(completed);

        JsonNode initialSkill = payload(tool(mcpUri, authHeader, sessionId, "get_answer_skill", "{}"));
        assertThat(initialSkill.path("skill").path("code").asText()).isEqualTo("eli5");
        assertThat(initialSkill.path("original").asText()).contains("name: eli5", "HTML artifact");
        String defaultRules = tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString();
        assertThat(defaultRules).contains("先在聊天正文里直接给出独立且完整的答案", "HTML artifact", "standard");
        assertThat(defaultRules.indexOf("## 主回答优先")).isLessThan(defaultRules.indexOf("HTML artifact"));
        assertThat(tool(mcpUri, authHeader, sessionId, "list_answer_skills", "{}").toString()).contains("eli5", "structured");

        JsonNode edited = payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_save_step",
                """
                {"expectedRevision":2,"field":"explainStyleRule","operation":"set","value":"FIRST_DRAFT_NOT_ACTIVE"}
                """));
        assertThat(edited.path("setupCompleted").asBoolean()).isTrue();
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .doesNotContain("FIRST_DRAFT_NOT_ACTIVE");
        assertThat(tool(mcpUri, authHeader, sessionId, "mcp_setup_finish",
                """
                {"expectedRevision":2,"requestId":"stale-revision"}
                """).toString()).contains("SETUP_CONFLICT");

        JsonNode cancelled = payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_cancel_draft",
                """
                {"expectedRevision":3}
                """));
        assertThat(cancelled.path("setupCompleted").asBoolean()).isTrue();
        assertThat(cancelled.path("hasDraft").asBoolean()).isFalse();

        payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_save_step",
                """
                {"expectedRevision":4,"field":"explainStyleRule","operation":"set","value":"CONFIRMED_EXPLAIN_STYLE"}
                """));
        payload(tool(mcpUri, authHeader, sessionId, "mcp_setup_finish",
                """
                {"expectedRevision":5,"requestId":"second-setup"}
                """));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("CONFIRMED_EXPLAIN_STYLE");

        HttpResponse<String> freshInit = postMcp(mcpUri, authHeader, null, initializeBody);
        String freshSession = freshInit.headers().firstValue("Mcp-Session-Id").orElse(null);
        postMcp(mcpUri, authHeader, freshSession,
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\",\"params\":{}}");
        assertThat(tool(mcpUri, authHeader, freshSession, "get_answer_explain_rules", "{}").toString())
                .contains("CONFIRMED_EXPLAIN_STYLE");

        JsonNode beforeEdit = payload(tool(mcpUri, authHeader, freshSession, "get_study_profile_for_edit", "{}"));
        String patch = JSON.createObjectNode()
                .put("profileCode", beforeEdit.path("profile").path("profileCode").asText())
                .put("expectedRevision", beforeEdit.path("revision").asText())
                .put("explainStyleRule", "PATCH_ONLY_EXPLAIN_STYLE").toString();
        JsonNode afterEdit = payload(tool(mcpUri, authHeader, freshSession, "patch_study_profile", patch));
        assertThat(afterEdit.path("profile").path("topics")).isEqualTo(beforeEdit.path("profile").path("topics"));
        assertThat(afterEdit.path("profile").path("techStackRule")).isEqualTo(beforeEdit.path("profile").path("techStackRule"));
        assertThat(afterEdit.path("profile").path("isDefault").asBoolean()).isTrue();
        assertThat(tool(mcpUri, authHeader, freshSession, "get_answer_explain_rules", "{}").toString())
                .contains("PATCH_ONLY_EXPLAIN_STYLE");
        assertThat(tool(mcpUri, authHeader, freshSession, "patch_study_profile", patch).toString())
                .contains("STUDY_PROFILE_CONFLICT");
        assertThat(payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_status", "{}"))
                .path("setupCompleted").asBoolean()).isTrue();

        // 新画像缺字段时不能确认；模拟完成状态写入失败后，画像与默认标记必须一起回滚。
        long revision = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_status", "{}"))
                .path("revision").asLong();
        JsonNode missing = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"profileCode","operation":"set","value":"rollback-test"}
                """.formatted(revision)));
        assertThat(missing.path("missingFields").toString()).contains("name", "topics");
        assertThat(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"missing-settings"}
                """.formatted(revision + 1)).toString()).contains("SETUP_INVALID");
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"name","operation":"set","value":"Rollback test"}
                """.formatted(revision + 1)));
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"scopeSource","operation":"set","value":"kb_category"}
                """.formatted(revision + 2)));
        jdbc.execute("""
                CREATE TRIGGER fail_mcp_setup_test BEFORE UPDATE ON knowledge_mcp_setup
                FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'intentional setup rollback test'
                """);
        try {
            assertThat(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                    """
                    {"expectedRevision":%d,"requestId":"rollback-test"}
                    """.formatted(revision + 3)).toString()).contains("SETUP_UNAVAILABLE");
        } finally {
            jdbc.execute("DROP TRIGGER fail_mcp_setup_test");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_study_profile WHERE profile_code='rollback-test'",
                Integer.class)).isZero();
        assertThat(tool(mcpUri, authHeader, freshSession, "get_answer_explain_rules", "{}").toString())
                .contains("PATCH_ONLY_EXPLAIN_STYLE");
        JsonNode resumable = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_status", "{}"));
        assertThat(resumable.path("hasDraft").asBoolean()).isTrue();
        assertThat(resumable.path("revision").asLong()).isEqualTo(revision + 3);

        // 取消用于回滚测试的草稿，再单独修改全局 Skill。
        JsonNode cleared = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_cancel_draft",
                """
                {"expectedRevision":%d}
                """.formatted(resumable.path("revision").asLong())));
        long skillBase = cleared.path("revision").asLong();
        assertThat(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"answerSkill","operation":"set","value":"not-registered"}
                """.formatted(skillBase)).toString()).contains("SETUP_INVALID");
        JsonNode skillDraft = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"answerSkill","operation":"set","value":"structured"}
                """.formatted(skillBase)));
        assertThat(skillDraft.path("fields").toString()).contains("answerSkill", "structured");
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("HTML artifact");
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"confirm-skill"}
                """.formatted(skillDraft.path("revision").asLong())));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("四步", "PATCH_ONLY_EXPLAIN_STYLE").doesNotContain("HTML artifact");
        assertThat(payload(tool(mcpUri, authHeader, freshSession, "get_answer_skill", "{}"))
                .path("skill").path("code").asText()).isEqualTo("structured");
        assertThat(payload(tool(mcpUri, authHeader, freshSession, "get_answer_skill",
                """
                {"skillCode":"eli5"}
                """)).path("skill").path("code").asText()).isEqualTo("eli5");
        assertThat(json(postMcp(mcpUri, authHeader, freshSession,
                """
                {"jsonrpc":"2.0","id":67,"method":"prompts/get","params":{"name":"explain_answer","arguments":{}}}
                """)).path("result").toString()).contains("四步", "PATCH_ONLY_EXPLAIN_STYLE");

        // 只改正文模式和提示词时，辅助 Skill 继续保持原来的 structured。
        JsonNode answerStatus = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_status", "{}"));
        long answerBase = answerStatus.path("revision").asLong();
        assertThat(answerStatus.path("availableAnswerModes").toString()).contains("standard", "concise", "detailed", "custom");
        JsonNode customMode = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"answerMode","operation":"set","value":"custom"}
                """.formatted(answerBase)));
        assertThat(customMode.path("missingFields").toString()).contains("answerPrompt");
        assertThat(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"missing-main-prompt"}
                """.formatted(answerBase + 1)).toString()).contains("SETUP_INVALID", "answerPrompt");
        JsonNode customPrompt = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"answerPrompt","operation":"set","value":"MAIN_ANSWER_CUSTOM_ONLY"}
                """.formatted(answerBase + 1)));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("standard").doesNotContain("MAIN_ANSWER_CUSTOM_ONLY");
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"main-answer-custom"}
                """.formatted(customPrompt.path("revision").asLong())));
        String customRules = tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString();
        assertThat(customRules).contains("MAIN_ANSWER_CUSTOM_ONLY", "先在聊天正文里直接给出独立且完整的答案", "structured");
        assertThat(customRules.indexOf("MAIN_ANSWER_CUSTOM_ONLY")).isLessThan(customRules.indexOf("## 可选补充"));
        assertThat(json(postMcp(mcpUri, authHeader, freshSession,
                """
                {"jsonrpc":"2.0","id":68,"method":"prompts/get","params":{"name":"explain_answer","arguments":{}}}
                """)).path("result").toString()).contains("MAIN_ANSWER_CUSTOM_ONLY", "## 主回答优先");

        // 关闭辅助不会改写已生效的主回答提示词。
        JsonNode disable = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"answerSkill","operation":"set","value":"none"}
                """.formatted(answerBase + 3)));
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"disable-aux"}
                """.formatted(disable.path("revision").asLong())));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("MAIN_ANSWER_CUSTOM_ONLY", "关闭辅助 Skill").doesNotContain("HTML artifact");

        // 整理偏好是独立配置，确认前不生效，两种 MCP 入口读取同一份生效配置。
        String defaultOrganize = tool(mcpUri, authHeader, sessionId, "get_knowledge_organize_rules", "{}").toString();
        assertThat(defaultOrganize).contains("独立追问单独成条", "自包含浅色 IDE 风格代码卡片", "实际保存位置");
        long orgBase = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_status", "{}"))
                .path("revision").asLong();
        JsonNode orgDraft = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"organizePreference","operation":"set","value":"ORG_PREF_ONLY"}
                """.formatted(orgBase)));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_knowledge_organize_rules", "{}").toString())
                .doesNotContain("ORG_PREF_ONLY");
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"organize-preference"}
                """.formatted(orgDraft.path("revision").asLong())));
        JsonNode rulesWithPref = tool(mcpUri, authHeader, sessionId, "get_knowledge_organize_rules", "{}");
        assertThat(rulesWithPref.toString()).contains("ORG_PREF_ONLY", "本次明确指定的要求优先于默认值");
        assertThat(json(postMcp(mcpUri, authHeader, freshSession,
                """
                {"jsonrpc":"2.0","id":69,"method":"prompts/get","params":{"name":"organize_knowledge","arguments":{}}}
                """)).path("result").path("messages").get(0).path("content").path("text").asText())
                .isEqualTo(rulesWithPref.path("content").get(0).path("text").asText());
        assertThat(tool(mcpUri, authHeader, sessionId, "get_answer_explain_rules", "{}").toString())
                .contains("MAIN_ANSWER_CUSTOM_ONLY").doesNotContain("ORG_PREF_ONLY");

        JsonNode resetOrganize = payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_save_step",
                """
                {"expectedRevision":%d,"field":"organizePreference","operation":"clear"}
                """.formatted(orgBase + 2)));
        payload(tool(mcpUri, authHeader, freshSession, "mcp_setup_finish",
                """
                {"expectedRevision":%d,"requestId":"reset-organize-preference"}
                """.formatted(resetOrganize.path("revision").asLong())));
        assertThat(tool(mcpUri, authHeader, sessionId, "get_knowledge_organize_rules", "{}").toString())
                .isEqualTo(defaultOrganize);

        // 两种协议下均校验工具调用与标准提示词调用，确保兼容仅支持 Tools 的客户端。
        HttpResponse<String> rulesResponse = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"get_knowledge_organize_rules","arguments":{}}}
                """);
        assertThat(rulesResponse.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(rulesResponse.body()).contains("knowledge-mcp 个人通用知识库整理规范", "questionText", "answerText", "summary");

        HttpResponse<String> promptResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":5,"method":"prompts/get","params":{"name":"organize_knowledge","arguments":{}}}
                """);
        assertThat(promptResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(promptResult.body()).contains("knowledge-mcp 个人通用知识库整理规范", "questionText", "answerText", "summary");

        HttpResponse<String> quizToolResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"prepare_quiz_question","arguments":{"topic":"Redis","includeExistingHints":false}}}
                """);
        assertThat(quizToolResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(quizToolResult.body()).contains("Redis", "只输出题目本身", "绝不输出任何答案");

        HttpResponse<String> explainToolResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"get_answer_explain_rules","arguments":{}}}
                """);
        assertThat(explainToolResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(explainToolResult.body()).contains("java-fullstack-interview", "Java 生态", "主回答优先", "关闭辅助 Skill");

        HttpResponse<String> profilesToolResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"list_study_profiles","arguments":{}}}
                """);
        assertThat(profilesToolResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(profilesToolResult.body()).contains("java-fullstack-interview");

        HttpResponse<String> quizPromptResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":9,"method":"prompts/get","params":{"name":"quiz_question","arguments":{"topic":"MySQL"}}}
                """);
        assertThat(quizPromptResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(quizPromptResult.body()).contains("MySQL", "只输出题目本身");

        HttpResponse<String> explainPromptResult = postMcp(mcpUri, authHeader, sessionId,
                """
                {"jsonrpc":"2.0","id":10,"method":"prompts/get","params":{"name":"explain_answer","arguments":{}}}
                """);
        assertThat(explainPromptResult.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(explainPromptResult.body()).contains("java-fullstack-interview", "主回答优先", "MAIN_ANSWER_CUSTOM_ONLY");
    }

    private static JsonNode tool(URI uri, String authorization, String sessionId, String name, String args)
            throws Exception {
        JsonNode response = json(postMcp(uri, authorization, sessionId,
                """
                {"jsonrpc":"2.0","id":35,"method":"tools/call","params":{"name":"%s","arguments":%s}}
                """.formatted(name, args)));
        assertThat(response.has("result")).as(response.toString()).isTrue();
        return response.path("result");
    }

    private static JsonNode payload(JsonNode toolResult) throws Exception {
        assertThat(toolResult.path("isError").asBoolean()).as(toolResult.toString()).isFalse();
        return JSON.readTree(toolResult.path("content").get(0).path("text").asText());
    }

    private static JsonNode json(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String body = response.body();
        String json = body.lines().filter(line -> line.startsWith("data:"))
                .map(line -> line.substring(5).strip()).findFirst().orElse(body);
        return JSON.readTree(json);
    }

    private static HttpResponse<String> postMcp(URI mcpUri, String authHeader, String sessionId, String body)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(mcpUri)
                .timeout(REQUEST_TIMEOUT)
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (sessionId != null) {
            builder.header("Mcp-Session-Id", sessionId);
        }
        return HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
