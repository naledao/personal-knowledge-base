package com.example.backend.config.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 使用专用测试数据库验证 V10 已完成的用户升级后不需要重新设置。 */
@EnabledIfEnvironmentVariable(named = "MCP_SETUP_TEST_JDBC_URL",
        matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost):[0-9]+/mcp_setup_test(\\?.*)?")
class McpAnswerSkillMigrationTests {
    @Test
    void upgradeKeepsCompletedSetupAndDraft() throws Exception {
        String jdbc = System.getenv("MCP_SETUP_TEST_JDBC_URL");
        String password = System.getenv("MCP_SETUP_TEST_PASSWORD");
        String schema = "mcp_skill_upgrade_" + Long.toUnsignedString(System.nanoTime());
        String upgradeJdbc = jdbc.replace("/mcp_setup_test", "/" + schema);
        try (var control = DriverManager.getConnection(jdbc, "root", password);
                var admin = control.createStatement()) {
            admin.execute("CREATE DATABASE " + schema);
            try {
                Flyway.configure().dataSource(upgradeJdbc, "root", password).target("10").load().migrate();
                try (var db = DriverManager.getConnection(upgradeJdbc, "root", password);
                        var sql = db.createStatement()) {
                    sql.executeUpdate("""
                            UPDATE knowledge_mcp_setup
                               SET revision=8, active_revision=7, draft_json='{"baseRevision":7}'
                             WHERE scope_key='knowledge-base'
                            """);
                }
                Flyway.configure().dataSource(upgradeJdbc, "root", password).target("17").load().migrate();
                try (var db = DriverManager.getConnection(upgradeJdbc, "root", password);
                        var sql = db.createStatement();
                        var result = sql.executeQuery("SELECT * FROM knowledge_mcp_setup")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong("revision")).isEqualTo(8);
                    assertThat(result.getLong("active_revision")).isEqualTo(7);
                    assertThat(result.getString("draft_json")).isEqualTo("{\"baseRevision\":7}");
                    assertThat(result.getString("answer_skill_code")).isEqualTo("eli5");
                    assertThat(result.getString("answer_mode")).isEqualTo("standard");
                    assertThat(result.getString("answer_prompt")).isNull();
                    assertThat(result.getString("organize_preference")).isNull();
                    assertThat(result.getString("post_quiz_action")).isNull();
                    assertThat(result.getString("quiz_phrasing_preference")).isNull();
                }
            } finally {
                admin.execute("DROP DATABASE " + schema);
            }
        }
    }
}
