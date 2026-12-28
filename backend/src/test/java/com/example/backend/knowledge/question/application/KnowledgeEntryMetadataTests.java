package com.example.backend.knowledge.question.application;

import com.example.backend.knowledge.question.domain.model.EntryType;
import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import com.example.backend.knowledge.tag.application.KnowledgeTagApplicationService;
import com.example.backend.knowledge.tag.domain.repository.KnowledgeTagRepository;
import com.example.backend.knowledge.topic.domain.model.KnowledgeTopic;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.util.List;
import java.util.Optional;
import com.example.backend.knowledge.category.application.KnowledgeCategoryApplicationService;
import com.example.backend.knowledge.category.application.KnowledgeCategoryIconApplicationService;
import com.example.backend.knowledge.read.interfaces.rest.KnowledgeReadController;
import com.example.backend.knowledge.topic.application.KnowledgeTopicApplicationService;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 验证通用知识条目类型校验、标签规范化与星标/置顶切换逻辑。 */
class KnowledgeEntryMetadataTests {
    @Test
    void normalizesEntryTypesAndRejectsUnknown() {
        assertThat(EntryType.normalize(null)).isEqualTo("note");
        assertThat(EntryType.normalize("  QA ")).isEqualTo("qa");
        assertThat(EntryType.normalize("guide")).isEqualTo("guide");
        assertThat(EntryType.normalize("CheatSheet")).isEqualTo("cheatsheet");
        assertThat(EntryType.normalizeNullable("  ")).isNull();
        assertThatThrownBy(() -> EntryType.normalize("interview"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizesAndDeduplicatesTagNames() {
        assertThat(KnowledgeTagApplicationService.normalizeTagNames(null)).isNull();
        assertThat(KnowledgeTagApplicationService.normalizeTagNames(List.of(" 高频 ", "", "速查", "高频")))
                .containsExactly("高频", "速查");
    }

    @Test
    void togglesStarAndPinStates() {
        KnowledgeQuestionRepository qRepo = mock(KnowledgeQuestionRepository.class);
        KnowledgeTopicRepository tRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeTagRepository tagRepo = mock(KnowledgeTagRepository.class);
        KnowledgeQuestionApplicationService service = new KnowledgeQuestionApplicationService(qRepo, tRepo, tagRepo);

        KnowledgeQuestion initial = new KnowledgeQuestion(10L, 1L, "Git 速查", null, "cheatsheet", "常用命令", null, false, false, List.of(), 0, null, null);
        KnowledgeQuestion starred = new KnowledgeQuestion(10L, 1L, "Git 速查", null, "cheatsheet", "常用命令", null, true, false, List.of(), 0, null, null);
        when(qRepo.findById(10L)).thenReturn(Optional.of(initial), Optional.of(starred));
        when(qRepo.updateStarred(10L, true)).thenReturn(1);
        when(tagRepo.findTagNamesByEntryId(10L)).thenReturn(List.of("速查"));

        KnowledgeQuestion updated = service.toggleStar(10L, null);
        assertThat(updated.starred()).isTrue();
        assertThat(updated.tags()).containsExactly("速查");
        verify(qRepo).updateStarred(10L, true);
    }

    @Test
    void createsEntryWithMetadataAndTags() {
        KnowledgeQuestionRepository qRepo = mock(KnowledgeQuestionRepository.class);
        KnowledgeTopicRepository tRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeTagRepository tagRepo = mock(KnowledgeTagRepository.class);
        KnowledgeQuestionApplicationService service = new KnowledgeQuestionApplicationService(qRepo, tRepo, tagRepo);

        when(tRepo.findById(2L)).thenReturn(Optional.of(new KnowledgeTopic(2L, 1L, "Git", null, 0, null, null)));
        when(qRepo.insert(any())).thenReturn(99L);
        when(qRepo.findById(99L)).thenReturn(Optional.of(
                new KnowledgeQuestion(99L, 2L, "Git 撤销指南", null, "guide", "常见撤销场景", "https://git-scm.com", false, false, List.of(), 0, null, null)));
        when(tagRepo.findTagNamesByEntryId(99L)).thenReturn(List.of("Git", "排错"));

        KnowledgeQuestion created = service.create(2L, "Git 撤销指南", null, "guide", "常见撤销场景", "https://git-scm.com", List.of("Git", "排错", "Git"), 0);
        assertThat(created.entryType()).isEqualTo("guide");
        assertThat(created.tags()).containsExactly("Git", "排错");
        verify(tagRepo).replaceEntryTags(99L, List.of("Git", "排错"));
    }

    @Test
    void passesNormalizedRecentSortToRepository() {
        KnowledgeQuestionRepository qRepo = mock(KnowledgeQuestionRepository.class);
        KnowledgeTopicRepository tRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeQuestionApplicationService service = new KnowledgeQuestionApplicationService(qRepo, tRepo);
        PageRequest req = PageRequest.of(1, 6);
        PagedResult<KnowledgeQuestion> empty = new PagedResult<>(1, 6, 0, 0, false, List.of());
        when(qRepo.findPage(any(), any(), any(), any(), any(), any())).thenReturn(empty);

        service.list(null, null, null, null, " RECENT ", req);
        service.list(null, null, null, null, "unknown", req);

        verify(qRepo).findPage(null, null, null, null, "recent", req);
        verify(qRepo).findPage(null, null, null, null, null, req);
    }

    @Test
    void toggleStarAcceptsEmptyFormUrlEncodedAndJsonBody() {
        KnowledgeCategoryApplicationService catSvc = mock(KnowledgeCategoryApplicationService.class);
        KnowledgeTopicApplicationService topSvc = mock(KnowledgeTopicApplicationService.class);
        KnowledgeQuestionApplicationService qSvc = mock(KnowledgeQuestionApplicationService.class);
        KnowledgeReadController controller = new KnowledgeReadController(catSvc, mock(KnowledgeCategoryIconApplicationService.class), topSvc, qSvc);
        KnowledgeQuestion expected = new KnowledgeQuestion(5L, 1L, "测试", null, "note", null, null, true, false, List.of(), 0, null, null);
        when(qSvc.toggleStar(5L, null)).thenReturn(expected);
        when(qSvc.toggleStar(5L, true)).thenReturn(expected);

        MockHttpServletRequest androidEmptyPatch = new MockHttpServletRequest("PATCH", "/api/questions/5/star");
        androidEmptyPatch.setContentType("application/x-www-form-urlencoded");
        assertThat(controller.toggleStar(5L, null, androidEmptyPatch).starred()).isTrue();
        verify(qSvc).toggleStar(5L, null);

        MockHttpServletRequest jsonPatch = new MockHttpServletRequest("PATCH", "/api/questions/5/star");
        jsonPatch.setContentType("application/json");
        jsonPatch.setContent("{\"starred\":true}".getBytes(StandardCharsets.UTF_8));
        assertThat(controller.toggleStar(5L, null, jsonPatch).starred()).isTrue();
        verify(qSvc).toggleStar(5L, true);
    }
}