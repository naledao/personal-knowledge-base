package com.example.backend.knowledge.question.application;

import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 验证存量纯文本检索列的分批游标回填与幂等性。 */
class QuestionPlainTextBackfillServiceTests {
    @Test
    void backfillsAcrossBatchesUsingCursorAndExtractsHtmlAndMarkdown() {
        KnowledgeQuestionRepository repository = mock(KnowledgeQuestionRepository.class);
        KnowledgeQuestion q1 = new KnowledgeQuestion(1L, 10L,
                "<!DOCTYPE html><html><head><style>body{color:red}</style></head><body><h1>什么是 MVCC</h1></body></html>",
                "<!DOCTYPE html><html><body><p>多版本并发控制</p><script>const x=1;</script></body></html>",
                "qa", "<div>核心摘要</div>", null, false, false, List.of(), 0, null, null);
        KnowledgeQuestion q2 = new KnowledgeQuestion(2L, 10L,
                "**Redis** 持久化", "## RDB 与 AOF", "note", null, null, false, false, List.of(), 1, null, null);
        KnowledgeQuestion q3 = new KnowledgeQuestion(3L, 10L,
                "纯文本标题", null, "note", null, null, false, false, List.of(), 2, null, null);

        when(repository.findUnindexedPlainTextBatch(0L, 2)).thenReturn(List.of(q1, q2));
        when(repository.findUnindexedPlainTextBatch(2L, 2)).thenReturn(List.of(q3));
        when(repository.updatePlainTextIfAbsent(anyLong(), any(), any(), any())).thenReturn(1);

        QuestionPlainTextBackfillService service = new QuestionPlainTextBackfillService(repository);
        int updated = service.backfillAll(2);

        assertThat(updated).isEqualTo(3);
        verify(repository).updatePlainTextIfAbsent(1L, "什么是 MVCC", "核心摘要", "多版本并发控制");
        verify(repository).updatePlainTextIfAbsent(2L, "Redis 持久化", null, "RDB 与 AOF");
        verify(repository).updatePlainTextIfAbsent(3L, "纯文本标题", null, null);
    }

    @Test
    void isIdempotentWhenNothingNeedsBackfill() {
        KnowledgeQuestionRepository repository = mock(KnowledgeQuestionRepository.class);
        when(repository.findUnindexedPlainTextBatch(0L, 100)).thenReturn(List.of());

        QuestionPlainTextBackfillService service = new QuestionPlainTextBackfillService(repository);
        assertThat(service.backfillAll()).isZero();
        verify(repository, never()).updatePlainTextIfAbsent(anyLong(), any(), any(), any());
    }
}
