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
        defaultProfile = new StudyProfileDetail("java", "Java 面试", true, "profile", List.of("Redis"), "Java", "四步", "", "");
        when(profiles.listDetails()).thenReturn(List.of(defaultProfile));
        stateRef = new AtomicReference<>(new McpSetupState(
                1L, 1, 1L, null, null, null, "eli5", "standard", null, null));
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
                    cur.answerPrompt(), cur.organizePreference()));
            return true;
        });
        when(repository.complete(anyLong(), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            long expected = inv.getArgument(0);
            McpSetupState cur = stateRef.get();
            if (cur.revision() != expected || cur.draftJson() == null) {
                return false;
            }
            stateRef.set(new McpSetupState(expected + 1, cur.schemaVersion(), expected + 1, null,
                    expected, inv.getArgument(1), inv.getArgument(2), inv.getArgument(3),
                    inv.getArgument(4), inv.getArgument(5)));
            return true;
        });
        service = new McpSetupService(repository, profiles, new StudyAnswerSkills(), new KnowledgeOrganizePreference());
    }

    @Test
    void persistsBothSettingsOnTargetProfileOnly() {
        var other = new StudyProfileDetail("other", "Other", false, "profile", List.of("SQL"), "", "", "原表述", "原动作");
        when(profiles.listDetails()).thenReturn(List.of(defaultProfile, other));
        var selected = service.saveStep(1L, "profileCode", "set", "other", null);
        assertThat(selected.fields().stream().filter(f -> f.id().equals("postQuizAction")).findFirst().orElseThrow().currentValue()).isEqualTo("原动作");
        service.saveStep(2L, "postQuizAction", "clear", null, null);
        service.saveStep(3L, "quizPhrasingPreference", "set", " 新表述 ", null);
        service.finish(4L, "request-1");
        verify(profiles).save(new StudyProfileManagementService.SaveStudyProfileCommand("other", "Other", true, "profile", List.of("SQL"), "", "", "新表述", ""));
    }

    @Test
    void validatesLengthAndRestoresTargetBaseline() {
        assertThatThrownBy(() -> service.saveStep(1L, "postQuizAction", "set", "a".repeat(4001), null)).isInstanceOf(McpSetupException.class);
        assertThatThrownBy(() -> service.saveStep(1L, "quizPhrasingPreference", "set", "a".repeat(4001), null)).isInstanceOf(McpSetupException.class);
        service.saveStep(1L, "postQuizAction", "set", "临时动作", null);
        var restored = service.saveStep(2L, "postQuizAction", "use_current", null, null);
        assertThat(restored.fields().stream().filter(f -> f.id().equals("postQuizAction")).findFirst().orElseThrow().proposedValue()).isEqualTo("");
    }
}