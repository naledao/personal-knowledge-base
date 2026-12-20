package com.example.backend.knowledge.setup.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.knowledge.organization.application.KnowledgeOrganizePreference;
import com.example.backend.knowledge.setup.domain.McpSetupException;
import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import com.example.backend.knowledge.setup.domain.McpSetupState;
import com.example.backend.knowledge.study.application.StudyAnswerSkills;
import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 验证出题后动作在 MCP 设置流与前端直连读写接口中的保存、清空与校验逻辑。 */
class McpSetupPostQuizActionTests {
    private McpSetupRepository repository;
    private StudyProfileManagementService profiles;
    private McpSetupService service;
    private AtomicReference<McpSetupState> stateRef;
    private StudyProfileDetail defaultProfile;

    @BeforeEach
    void setUp() throws IOException {
        repository = mock(McpSetupRepository.class);
        profiles = mock(StudyProfileManagementService.class);
        defaultProfile = new StudyProfileDetail("java", "Java 面试", true, "profile", List.of("Redis"), "Java", "四步");
        when(profiles.listDetails()).thenReturn(List.of(defaultProfile));
        stateRef = new AtomicReference<>(new McpSetupState(
                1L, 1, 1L, null, null, null, "eli5", "standard", null, null, null, null));
        when(repository.read()).thenAnswer(inv -> stateRef.get());
        when(repository.lock()).thenAnswer(inv -> stateRef.get());
        when(repository.saveDraft(anyLong(), any())).thenAnswer(inv -> {
            long expected = inv.getArgument(0);
            String draftJson = inv.getArgument(1);
            McpSetupState cur = stateRef.get();
            if (cur.revision() != expected) {
                return false;
            }
            stateRef.set(new McpSetupState(cur.revision() + 1, cur.schemaVersion(), cur.activeRevision(), draftJson,
                    cur.committedDraftRevision(), cur.committedRequestId(), cur.answerSkillCode(), cur.answerMode(),
                    cur.answerPrompt(), cur.organizePreference(), cur.postQuizAction(), cur.quizPhrasingPreference()));
            return true;
        });
        when(repository.complete(anyLong(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            long expected = inv.getArgument(0);
            McpSetupState cur = stateRef.get();
            if (cur.revision() != expected || cur.draftJson() == null) {
                return false;
            }
            stateRef.set(new McpSetupState(expected + 1, cur.schemaVersion(), expected + 1, null,
                    expected, inv.getArgument(1), inv.getArgument(2), inv.getArgument(3),
                    inv.getArgument(4), inv.getArgument(5), inv.getArgument(6), inv.getArgument(7)));
            return true;
        });
        when(repository.updatePostQuizAction(anyLong(), any(), any())).thenAnswer(inv -> {
            long expected = inv.getArgument(0);
            String action = inv.getArgument(1);
            String draftJson = inv.getArgument(2);
            McpSetupState cur = stateRef.get();
            if (cur.revision() != expected) {
                return false;
            }
            stateRef.set(new McpSetupState(cur.revision() + 1, cur.schemaVersion(), cur.activeRevision(), draftJson,
                    cur.committedDraftRevision(), cur.committedRequestId(), cur.answerSkillCode(), cur.answerMode(),
                    cur.answerPrompt(), cur.organizePreference(), action, cur.quizPhrasingPreference()));
            return true;
        });
        when(repository.updateQuizPhrasingPreference(anyLong(), any(), any())).thenAnswer(inv -> {
            long expected = inv.getArgument(0);
            String phrasing = inv.getArgument(1);
            String draftJson = inv.getArgument(2);
            McpSetupState cur = stateRef.get();
            if (cur.revision() != expected) {
                return false;
            }
            stateRef.set(new McpSetupState(cur.revision() + 1, cur.schemaVersion(), cur.activeRevision(), draftJson,
                    cur.committedDraftRevision(), cur.committedRequestId(), cur.answerSkillCode(), cur.answerMode(),
                    cur.answerPrompt(), cur.organizePreference(), cur.postQuizAction(), phrasing));
            return true;
        });
        service = new McpSetupService(repository, profiles, new StudyAnswerSkills(), new KnowledgeOrganizePreference());
    }

    @Test
    void statusAndMcpSetupFlowPersistAndClearPostQuizAction() {
        var initial = service.status();
        var field = initial.fields().stream().filter(f -> "postQuizAction".equals(f.id())).findFirst().orElseThrow();
        assertThat(field.required()).isFalse();
        assertThat(field.currentValue()).isEqualTo("");

        var drafted = service.saveStep(1L, "postQuizAction", "set", "  出题后调用邮件提醒工具  ", null);
        assertThat(drafted.revision()).isEqualTo(2L);
        var draftedField = drafted.fields().stream().filter(f -> "postQuizAction".equals(f.id())).findFirst().orElseThrow();
        assertThat(draftedField.proposedValue()).isEqualTo("出题后调用邮件提醒工具");
        assertThat(draftedField.state()).isEqualTo("CHANGED");
        assertThat(service.getPostQuizActionSettings().postQuizAction()).isEmpty();

        service.finish(2L, "req-1");
        assertThat(service.getPostQuizActionSettings().postQuizAction()).isEqualTo("出题后调用邮件提醒工具");

        var clearedDraft = service.saveStep(3L, "postQuizAction", "clear", null, null);
        service.finish(clearedDraft.revision(), "req-2");
        assertThat(service.getPostQuizActionSettings().postQuizAction()).isEmpty();
        assertThat(stateRef.get().postQuizAction()).isNull();
    }

    @Test
    void directUpdatePostQuizActionSavesClearsAndValidatesLength() {
        var saved = service.updatePostQuizAction("  出题后记录到学习日志  ");
        assertThat(saved.postQuizAction()).isEqualTo("出题后记录到学习日志");
        assertThat(saved.revision()).isEqualTo(2L);
        verify(repository).updatePostQuizAction(eq(1L), eq("出题后记录到学习日志"), eq(null));

        var cleared = service.updatePostQuizAction("   ");
        assertThat(cleared.postQuizAction()).isEmpty();
        assertThat(stateRef.get().postQuizAction()).isNull();

        assertThatThrownBy(() -> service.updatePostQuizAction("a".repeat(4001)))
                .isInstanceOf(McpSetupException.class)
                .hasMessageContaining("4000");
    }

    @Test
    void quizPhrasingPreferenceSupportsMcpSetupFlowAndDirectUpdate() {
        var drafted = service.saveStep(1L, "quizPhrasingPreference", "set", "  使用简洁的面试官追问口吻  ", null);
        var field = drafted.fields().stream().filter(f -> "quizPhrasingPreference".equals(f.id())).findFirst().orElseThrow();
        assertThat(field.proposedValue()).isEqualTo("使用简洁的面试官追问口吻");
        assertThat(service.getQuizPhrasingPreferenceSettings().quizPhrasingPreference()).isEmpty();

        service.finish(drafted.revision(), "req-phrasing-1");
        assertThat(service.getQuizPhrasingPreferenceSettings().quizPhrasingPreference()).isEqualTo("使用简洁的面试官追问口吻");

        var updated = service.updateQuizPhrasingPreference("  优先结合真实线上故障场景提问  ");
        assertThat(updated.quizPhrasingPreference()).isEqualTo("优先结合真实线上故障场景提问");
        verify(repository).updateQuizPhrasingPreference(eq(3L), eq("优先结合真实线上故障场景提问"), eq(null));

        var cleared = service.updateQuizPhrasingPreference("   ");
        assertThat(cleared.quizPhrasingPreference()).isEmpty();
        assertThat(stateRef.get().quizPhrasingPreference()).isNull();

        assertThatThrownBy(() -> service.updateQuizPhrasingPreference("a".repeat(4001)))
                .isInstanceOf(McpSetupException.class)
                .hasMessageContaining("4000");
    }

    @Test
    void directUpdatePostQuizActionSyncsExistingDraftSoFinishDoesNotOverwrite() {
        var drafted = service.saveStep(1L, "postQuizAction", "set", "旧草稿动作", null);
        assertThat(drafted.revision()).isEqualTo(2L);

        var updated = service.updatePostQuizAction("Web 端最新动作");
        assertThat(updated.postQuizAction()).isEqualTo("Web 端最新动作");
        assertThat(updated.revision()).isEqualTo(3L);

        var status = service.status();
        var field = status.fields().stream().filter(f -> "postQuizAction".equals(f.id())).findFirst().orElseThrow();
        assertThat(field.currentValue()).isEqualTo("Web 端最新动作");
        assertThat(field.proposedValue()).isEqualTo("Web 端最新动作");

        service.finish(updated.revision(), "req-sync");
        assertThat(service.getPostQuizActionSettings().postQuizAction()).isEqualTo("Web 端最新动作");
    }
}