package com.example.backend.config.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 验证 V17 全局出题设置迁移至全部已有画像，并废弃旧草稿。 */
@EnabledIfEnvironmentVariable(named = "MCP_SETUP_TEST_JDBC_URL",
        matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost):[0-9]+/mcp_setup_test(\\?.*)?")
class QuizProfileSettingsMigrationTests {
    @Test
    void upgradeCopiesSettingsAndInvalidatesDraft() throws Exception {
        String jdbc = System.getenv("MCP_SETUP_TEST_JDBC_URL");
        String password = System.getenv("MCP_SETUP_TEST_PASSWORD");
        String schema = "mcp_quiz_upgrade_" + Long.toUnsignedString(System.nanoTime());
        String upgradeJdbc = jdbc.replace("/mcp_setup_test", "/" + schema);
        try (var control = DriverManager.getConnection(jdbc, "root", password);
                var admin = control.createStatement()) {
            admin.execute("CREATE DATABASE " + schema);
            try {
                Flyway.configure().dataSource(upgradeJdbc, "root", password).target("17").load().migrate();
                try (var db = DriverManager.getConnection(upgradeJdbc, "root", password);
                        var sql = db.createStatement()) {
                    sql.executeUpdate("INSERT INTO knowledge_study_profile (profile_code, name) VALUES ('other', 'Other')");
                    sql.executeUpdate("""
                            UPDATE knowledge_mcp_setup
                               SET post_quiz_action='旧动作', quiz_phrasing_preference='旧表述', revision=8, active_revision=7, draft_json='{"baseRevision":7}'
                             WHERE scope_key='knowledge-base'
                            """);
                }
                Flyway.configure().dataSource(upgradeJdbc, "root", password).load().migrate();
                try (var db = DriverManager.getConnection(upgradeJdbc, "root", password);
                        var sql = db.createStatement();
                        var result = sql.executeQuery("SELECT * FROM knowledge_mcp_setup")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong("revision")).isEqualTo(9);
                    assertThat(result.getLong("active_revision")).isEqualTo(7);
                    assertThat(result.getString("draft_json")).isNull();
                    assertThat(result.getString("answer_skill_code")).isEqualTo("eli5");
                    assertThat(result.getString("answer_mode")).isEqualTo("standard");
                    assertThat(result.getString("answer_prompt")).isNull();
                    assertThat(result.getString("organize_preference")).isNull();
                    assertThat(result.getString("post_quiz_action")).isEqualTo("旧动作");
                    assertThat(result.getString("quiz_phrasing_preference")).isEqualTo("旧表述");
                    try (var rows = sql.executeQuery("SELECT * FROM knowledge_study_profile")) {
                        int count = 0;
                        while (rows.next()) {
                            assertThat(rows.getString("post_quiz_action")).isEqualTo("旧动作");
                            assertThat(rows.getString("quiz_phrasing_preference")).isEqualTo("旧表述");
                            count++;
                        }
                        assertThat(count).isEqualTo(2);
                    }
                }
            } finally {
                admin.execute("DROP DATABASE " + schema);
            }
        }
    }
}
