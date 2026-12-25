package com.example.backend.knowledge.search.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeSearchServiceTests {
    private KnowledgeSearchRepository repository;
    private KnowledgeSearchService service;

    @BeforeEach
    void setUp() {
        repository = mock(KnowledgeSearchRepository.class);
        when(repository.search(any(), anyList(), anyString(), anyInt())).thenReturn(List.of());
        service = new KnowledgeSearchService(repository);
    }

    private static KnowledgeSearchCandidate candidate(KnowledgeSearchKind kind, long id, String title, String body) {
        return new KnowledgeSearchCandidate(kind, id, title, body, 1, body == null ? 0 : body.length(), null);
    }

    @Test
    void smartPaginationPreservesRankingAndSkipsMissingQuestions() {
        var ids = List.of(9L, 8L, 7L, 6L);
        when(repository.findQuestionsByIds(ids)).thenReturn(List.of(
                candidate(KnowledgeSearchKind.QUESTION, 9, "语义匹配", null),
                candidate(KnowledgeSearchKind.QUESTION, 7, "Redis", null),
                candidate(KnowledgeSearchKind.QUESTION, 6, "Redis 事务", null)));
        var first = service.assembleSmart("Redis", ids, "hybrid", 1, 2, Map.of(9L, 100, 8L, 98, 7L, 96, 6L, 95));
        var second = service.assembleSmart("Redis", ids, "hybrid", 99, 2, Map.of(9L, 100, 8L, 98, 7L, 96, 6L, 95));
        assertThat(first.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(9L, 7L);
        assertThat(second.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(6L);
        assertThat(first.items()).extracting(KnowledgeSearchResult.Hit::score).containsExactly(100, 96);
        assertThat(second.items()).extracting(KnowledgeSearchResult.Hit::score).containsExactly(95);
        assertThat(second.page()).isEqualTo(2);
        assertThat(second.total()).isEqualTo(3);
        assertThat(second.counts()).isEqualTo(new KnowledgeSearchResult.Counts(3, 0, 0, 3));
        verify(repository).findQuestionBodies(List.of(9L, 7L));
        verify(repository).findQuestionBodies(List.of(6L));
    }

    @Test
    void normalizesTermsAndUsesLongestAsLead() {
        service.search("  Redis   redis  持久化 ", "all", 1, 10);
        verify(repository).search(KnowledgeSearchKind.QUESTION, List.of("redis", "持久化"), "redis",
                KnowledgeSearchService.CANDIDATE_LIMIT);
    }

    @Test
    void ranksTitleMatchesAboveBodyMatchesAcrossKinds() {
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt())).thenReturn(List.of(
                candidate(KnowledgeSearchKind.QUESTION, 1, "什么是缓存击穿？", "Redis 可以用互斥锁解决"),
                candidate(KnowledgeSearchKind.QUESTION, 2, "Redis 为什么快？", null)));
        when(repository.search(eq(KnowledgeSearchKind.CATEGORY), anyList(), anyString(), anyInt())).thenReturn(List.of(
                candidate(KnowledgeSearchKind.CATEGORY, 3, "Redis", "")));

        when(repository.findQuestionBodies(List.of(2L, 1L))).thenReturn(Map.of(1L, "Redis 可以用互斥锁解决"));
        KnowledgeSearchResult result = service.search("redis", null, 1, 10);

        assertThat(result.mode()).isEqualTo("keyword");
        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(3L, 2L, 1L);
        assertThat(result.items().get(0).breadcrumb()).isEqualTo("知识分类");
        assertThat(result.items().get(2).answerMatch()).isTrue();
        assertThat(result.items().get(1).answerMatch()).isFalse();
        assertThat(result.counts()).isEqualTo(new KnowledgeSearchResult.Counts(3, 1, 0, 2));
    }

    @Test
    void filtersByTypeWhileKeepingAllCountsAndClampingPage() {
        when(repository.search(eq(KnowledgeSearchKind.TOPIC), anyList(), anyString(), anyInt())).thenReturn(List.of(
                candidate(KnowledgeSearchKind.TOPIC, 1, "Vue", null),
                candidate(KnowledgeSearchKind.TOPIC, 2, "Vue 路由", null),
                candidate(KnowledgeSearchKind.TOPIC, 3, "Vue 组件", null)));
        when(repository.search(eq(KnowledgeSearchKind.CATEGORY), anyList(), anyString(), anyInt())).thenReturn(List.of(
                candidate(KnowledgeSearchKind.CATEGORY, 9, "Vue", null)));

        KnowledgeSearchResult result = service.search("vue", "TOPIC", 99, 2);

        assertThat(result.type()).isEqualTo("topic");
        assertThat(result.total()).isEqualTo(3);
        assertThat(result.totalPages()).isEqualTo(2);
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(3L);
        assertThat(result.counts().all()).isEqualTo(4);
    }

    @Test
    void flagsTruncationWhenCandidateLimitReached() {
        List<KnowledgeSearchCandidate> many = java.util.stream.LongStream.rangeClosed(1, KnowledgeSearchService.CANDIDATE_LIMIT)
                .mapToObj(id -> candidate(KnowledgeSearchKind.QUESTION, id, "a" + id, null)).toList();
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt())).thenReturn(many);
        KnowledgeSearchResult result = service.search("a", "all", 1, 10);
        assertThat(result.truncated()).isTrue();
        assertThat(result.total()).isEqualTo(500);
        assertThat(result.counts().question()).isEqualTo(500);
        verify(repository).findQuestionBodies(java.util.stream.LongStream.rangeClosed(1, 10).boxed().toList());
    }

    @Test
    void skipsBodyLookupWhenPageContainsNoQuestions() {
        assertThat(service.search("redis", "all", 1, 10).items()).isEmpty();
        verify(repository, never()).findQuestionBodies(anyList());
        when(repository.search(eq(KnowledgeSearchKind.CATEGORY), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(candidate(KnowledgeSearchKind.CATEGORY, 1, "Redis", "分类")));
        service.search("redis", "category", 1, 10);
        verify(repository, never()).findQuestionBodies(anyList());
    }

    @Test
    void loadsOnlyCurrentPageAndPreservesOrderWithMissingAndUnmatchedBodies() {
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(
                        candidate(KnowledgeSearchKind.QUESTION, 1, "Redis", null),
                        new KnowledgeSearchCandidate(KnowledgeSearchKind.QUESTION, 2, "Redis A", null, 0, 0, null, null, "删除后的摘要", false, false),
                        new KnowledgeSearchCandidate(KnowledgeSearchKind.QUESTION, 3, "Redis B", null, 0, 0, null, null, "题干命中摘要", false, false),
                        new KnowledgeSearchCandidate(KnowledgeSearchKind.QUESTION, 4, "其他条目", null, 0, 0, null, null, "Redis 摘要命中", false, false),
                        candidate(KnowledgeSearchKind.QUESTION, 5, "其他条目", null)));
        Map<Long, String> bodies = new java.util.LinkedHashMap<>();
        bodies.put(4L, "无匹配正文");
        bodies.put(3L, "无匹配正文");
        when(repository.findQuestionBodies(List.of(4L, 5L))).thenReturn(bodies);
        KnowledgeSearchResult result = service.search("redis", "question", 2, 3);
        verify(repository).findQuestionBodies(List.of(4L, 5L));
        when(repository.findQuestionBodies(List.of(1L, 2L, 3L, 4L))).thenReturn(bodies);
        result = service.search("redis", "question", 1, 4);
        verify(repository).findQuestionBodies(List.of(1L, 2L, 3L, 4L));
        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(1L, 2L, 3L, 4L);
        assertThat(result.items().subList(1, 4)).extracting(KnowledgeSearchResult.Hit::excerpt)
                .containsExactly("删除后的摘要", "题干命中摘要", "Redis 摘要命中");
        assertThat(result.items()).noneMatch(KnowledgeSearchResult.Hit::answerMatch);
        assertThat(result.total()).isEqualTo(5);
    }

    @Test
    void titleOnlyMatchWithoutSummaryFallsBackToBodyPreview() {
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(candidate(KnowledgeSearchKind.QUESTION, 1, "Redis", null)));
        String emoji = new String(Character.toChars(0x1F600));
        when(repository.findQuestionBodies(List.of(1L))).thenReturn(Map.of(1L, emoji.repeat(200)));
        KnowledgeSearchResult.Hit hit = service.search("redis", "question", 1, 10).items().get(0);
        assertThat(hit.answerMatch()).isFalse();
        assertThat(hit.excerpt()).isEqualTo(emoji.repeat(KnowledgeSearchService.EXCERPT_LENGTH) + "…");
    }

    @Test
    void excerptUsesUnicodeCodePoints() {
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(candidate(KnowledgeSearchKind.QUESTION, 1, "条目", null)));
        String emoji = new String(Character.toChars(0x1F600));
        when(repository.findQuestionBodies(List.of(1L)))
                .thenReturn(Map.of(1L, emoji.repeat(80) + "Redis" + emoji.repeat(180)));
        String excerpt = service.search("redis", "question", 1, 10).items().get(0).excerpt();
        assertThat(excerpt).isEqualTo("…" + emoji.repeat(35) + "Redis" + emoji.repeat(120) + "…");
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> service.search("  ", "all", 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("x".repeat(101), "all", 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("vue", "invalid-mode", "all", 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("vue", "answer", 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("vue", "all", 0, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("vue", "all", 1, 51)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void limitsTermCount() {
        assertThat(KnowledgeSearchService.parseTerms("a b c d e f g")).containsExactly("a", "b", "c", "d", "e");
    }

    @Test
    void excerptCentersOnFirstHitAndMarksTruncatedWindow() {
        String body = "x".repeat(300) + " Redis 持久化 " + "y".repeat(300);
        // 模拟数据库窗口：从第 251 个字符开始，完整正文更长。
        String window = body.substring(250, 450);
        KnowledgeSearchCandidate windowed = new KnowledgeSearchCandidate(
                KnowledgeSearchKind.QUESTION, 1, "t", window, 251, body.length(), null);

        String excerpt = KnowledgeSearchService.excerpt(windowed, List.of("redis"));

        assertThat(excerpt).startsWith("…").endsWith("…").contains("Redis 持久化");
        assertThat(excerpt.length()).isEqualTo(KnowledgeSearchService.EXCERPT_LENGTH + 2);
    }

    @Test
    void shortExcerptIsReturnedWhole() {
        assertThat(KnowledgeSearchService.excerpt(candidate(KnowledgeSearchKind.TOPIC, 1, "t", "  短\n描述 "), List.of("描述")))
                .isEqualTo("短 描述");
    }

    @Test
    void keywordModeDoesNotLookupQuestionById() {
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(candidate(KnowledgeSearchKind.QUESTION, 7, "第 42 条优化建议", "正文")));

        KnowledgeSearchResult result = service.search("42", "keyword", "all", 1, 10);

        assertThat(result.mode()).isEqualTo("keyword");
        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(7L);
        verify(repository, never()).findQuestionById(anyLong());
    }

    @Test
    void exactModeReturnsOnlyExactQuestionMatchWithoutTextSearch() {
        KnowledgeSearchCandidate exact = new KnowledgeSearchCandidate(
                KnowledgeSearchKind.QUESTION, 42, "什么是 MVCC？", "多版本并发控制原理", 1, 9, "MySQL / 事务与锁");
        when(repository.findQuestionById(42L)).thenReturn(Optional.of(exact));

        KnowledgeSearchResult result = service.search("42", "exact", "all", 1, 10);

        assertThat(result.mode()).isEqualTo("exact");
        assertThat(result.terms()).isEmpty();
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).id()).isEqualTo(42L);
        assertThat(result.items().get(0).breadcrumb()).isEqualTo("MySQL / 事务与锁");
        assertThat(result.items().get(0).score()).isEqualTo(100);
        assertThat(result.counts()).isEqualTo(new KnowledgeSearchResult.Counts(1, 0, 0, 1));
        verify(repository, never()).search(any(), anyList(), anyString(), anyInt());
    }

    @Test
    void exactModeReturnsEmptyWhenQuestionDoesNotExist() {
        when(repository.findQuestionById(999L)).thenReturn(Optional.empty());

        KnowledgeSearchResult result = service.search("999", "exact", "all", 1, 10);

        assertThat(result.mode()).isEqualTo("exact");
        assertThat(result.items()).isEmpty();
        assertThat(result.counts()).isEqualTo(new KnowledgeSearchResult.Counts(0, 0, 0, 0));
        verify(repository, never()).search(any(), anyList(), anyString(), anyInt());
    }

    @Test
    void exactModeRejectsNonNumericQuestionId() {
        assertThatThrownBy(() -> service.search("#42", "exact", "all", 1, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("Redis", "exact", "all", 1, 10))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }
@Test
    void scoresHtmlTitleOnPlainTextAndStripsStyleScriptFromExcerpt() {
        String htmlTitle = "<!DOCTYPE html><html><head><style>.t{display:flex;color:#333}</style></head><body><h1>Redis</h1></body></html>";
        String htmlBody = "<!DOCTYPE html><html><head><style>body{font-size:14px;}</style></head><body><p>Redis 支持 RDB 与 AOF 持久化。</p><script>const fn = function(){};</script></body></html>";
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt())).thenReturn(List.of(
                candidate(KnowledgeSearchKind.QUESTION, 1, "普通条目", "正文提及 Redis"),
                candidate(KnowledgeSearchKind.QUESTION, 2, htmlTitle, null)));
        when(repository.findQuestionBodies(List.of(2L, 1L)))
                .thenReturn(Map.of(1L, "正文提及 Redis", 2L, htmlBody));

        KnowledgeSearchResult result = service.search("redis", "all", 1, 10);

        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::id).containsExactly(2L, 1L);
        KnowledgeSearchResult.Hit top = result.items().get(0);
        assertThat(top.title()).isEqualTo("Redis");
        assertThat(top.excerpt()).isEqualTo("Redis 支持 RDB 与 AOF 持久化。");
        assertThat(top.excerpt()).doesNotContain("style", "font-size", "script", "function");
    }

    @Test
    void fallsBackToSummaryWhenBodyHasNoPlainText() {
        String html = "<style>body{color:red}</style><script>alert(1);</script>";
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(
                        new KnowledgeSearchCandidate(KnowledgeSearchKind.QUESTION, 1, "Redis", null,
                                1, 0, null, null, "空正文摘要", false, false),
                        new KnowledgeSearchCandidate(KnowledgeSearchKind.QUESTION, 2, "Redis", html,
                                1, html.length(), null, null, "HTML 正文摘要", false, false)));

        KnowledgeSearchResult result = service.search("redis", "all", 1, 10);

        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::excerpt)
                .containsExactlyInAnyOrder("空正文摘要", "HTML 正文摘要");
    }

    @Test
    void locatesKeywordInWindowedHtmlBodyAndPreservesEllipses() {
        String prefix = "甲".repeat(80);
        String suffix = "乙".repeat(180);
        String html = "<p>" + prefix + "Redis" + suffix + "</p>";
        KnowledgeSearchCandidate window = new KnowledgeSearchCandidate(
                KnowledgeSearchKind.QUESTION, 1, "条目", html, 10, html.length() + 100, null);
        when(repository.search(eq(KnowledgeSearchKind.QUESTION), anyList(), anyString(), anyInt()))
                .thenReturn(List.of(window));
        when(repository.findQuestionBodies(List.of(1L))).thenReturn(Map.of(1L, html));

        KnowledgeSearchResult result = service.search("redis", "all", 1, 10);

        String expected = "…" + "甲".repeat(35) + "Redis" + "乙".repeat(120) + "…";
        assertThat(result.items()).extracting(KnowledgeSearchResult.Hit::excerpt).containsExactly(expected);
        assertThat(KnowledgeSearchService.excerpt(window, List.of("redis"))).isEqualTo(expected);
    }
}
