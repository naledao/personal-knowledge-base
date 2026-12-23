package com.example.backend.knowledge.study.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import com.example.backend.knowledge.study.infrastructure.config.ConfigStudyProfileRepository;
import com.example.backend.knowledge.study.infrastructure.config.StudyGuidanceProperties;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 验证学习画像管理应用服务的增删改查、默认切换与边界保护。 */
class StudyProfileManagementServiceTests {
    @Test
    void createsUpdatesSwitchesDefaultAndDeletesProfiles() {
        ConfigStudyProfileRepository repo = new ConfigStudyProfileRepository(new StudyGuidanceProperties());
        StudyProfileManagementService service = new StudyProfileManagementService(repo);

        assertThat(service.listDetails()).hasSize(1);
        assertThat(service.getDetail(null).profileCode()).isEqualTo("java-fullstack-interview");

        StudyProfileDetail created = service.save(new SaveStudyProfileCommand(
                "ai-agent", "AI Agent 专项", false, "profile",
                List.of("MCP", "RAG", "MCP"), "以 Java Spring AI 为主", "多画流程图"));
        assertThat(created.profileCode()).isEqualTo("ai-agent");
        assertThat(created.isDefault()).isFalse();
        assertThat(created.topics()).containsExactly("MCP", "RAG");

        StudyProfileDetail switched = service.setDefault("ai-agent");
        assertThat(switched.isDefault()).isTrue();
        assertThat(service.getDetail("java-fullstack-interview").isDefault()).isFalse();

        service.delete("ai-agent");
        assertThat(service.listDetails()).hasSize(1);
        assertThat(service.getDetail(null).profileCode()).isEqualTo("java-fullstack-interview");
        assertThat(service.getDetail(null).isDefault()).isTrue();

        assertThatThrownBy(() -> service.delete("java-fullstack-interview"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsInvalidProfileCode() {
        ConfigStudyProfileRepository repo = new ConfigStudyProfileRepository(new StudyGuidanceProperties());
        StudyProfileManagementService service = new StudyProfileManagementService(repo);

        assertThatThrownBy(() -> service.save(new SaveStudyProfileCommand(
                "invalid code!", "非法标识", false, "profile", List.of("Redis"), null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test
    void preservesOmittedQuizSettingsAndClearsExplicitEmptyValues() {
        var service = new StudyProfileManagementService(new ConfigStudyProfileRepository(new StudyGuidanceProperties()));
        var created = service.save(new SaveStudyProfileCommand("quiz", "Quiz", false, "profile",
                List.of("Redis"), "", "", "简洁提问", "发送通知"));
        assertThat(created.quizPhrasingPreference()).isEqualTo("简洁提问");
        assertThat(service.setDefault("quiz").postQuizAction()).isEqualTo("发送通知");
        var preserved = service.save(new SaveStudyProfileCommand("quiz", "Quiz", null, "profile",
                List.of("Redis"), "", ""));
        assertThat(preserved.quizPhrasingPreference()).isEqualTo("简洁提问");
        assertThat(preserved.postQuizAction()).isEqualTo("发送通知");
        var snapshot = service.getEditSnapshot("quiz");
        var patched = service.patch("quiz", snapshot.revision(), null, null, null, null, null, "", null);
        assertThat(patched.profile().quizPhrasingPreference()).isEmpty();
        assertThat(patched.profile().postQuizAction()).isEqualTo("发送通知");
        var cleared = service.save(new SaveStudyProfileCommand("quiz", "Quiz", null, "profile",
                List.of("Redis"), "", "", null, ""));
        assertThat(cleared.postQuizAction()).isEmpty();
        assertThatThrownBy(() -> service.save(new SaveStudyProfileCommand("quiz", "Quiz", null, "profile",
                List.of("Redis"), "", "", "x".repeat(4001), null))).isInstanceOf(IllegalArgumentException.class);
    }

}
