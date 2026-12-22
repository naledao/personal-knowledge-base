package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.application.KnowledgeSearchKind;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 验证搜索仓储的 LIKE 转义、按类型分派、按主键查询及 ngram 全文索引查询构建策略。 */
class MyBatisKnowledgeSearchRepositoryTests {
    @Test
    void escapesLikeWildcards() {
        assertThat(MyBatisKnowledgeSearchRepository.escapeLike("100%_done!")).isEqualTo("100!%!_done!!");
    }

    @Test
    void dispatchesByKindWithEscapedPatterns() {
        KnowledgeSearchMapper mapper = mock(KnowledgeSearchMapper.class);
        KnowledgeSearchRow row = new KnowledgeSearchRow();
        row.setId(5L);
        row.setTitle("Spring");
        when(mapper.searchTopics(List.of("%a!_b%"), "a_b", 10)).thenReturn(List.of(row));

        var result = new MyBatisKnowledgeSearchRepository(mapper)
                .search(KnowledgeSearchKind.TOPIC, List.of("a_b"), "a_b", 10);

        assertThat(result).singleElement().satisfies(candidate -> {
            assertThat(candidate.kind()).isEqualTo(KnowledgeSearchKind.TOPIC);
            assertThat(candidate.id()).isEqualTo(5L);
            assertThat(candidate.bodyOffset()).isEqualTo(1);
            assertThat(candidate.bodyLength()).isZero();
        });
        verify(mapper, never()).searchQuestions(anyList(), any(), anyString(), anyInt());
    }

    @Test
    void findsQuestionByIdWhenPresentAndReturnsEmptyWhenMissing() {
        KnowledgeSearchMapper mapper = mock(KnowledgeSearchMapper.class);
        KnowledgeSearchRow row = new KnowledgeSearchRow();
        row.setId(42L);
        row.setTitle("JVM 内存模型");
        row.setBody("程序计数器、虚拟机栈...");
        row.setBodyOffset(1);
        row.setBodyLength(12);
        row.setBreadcrumb("Java / JVM");
        when(mapper.findQuestionById(42L)).thenReturn(row);
        when(mapper.findQuestionById(99L)).thenReturn(null);

        MyBatisKnowledgeSearchRepository repo = new MyBatisKnowledgeSearchRepository(mapper);

        assertThat(repo.findQuestionById(42L)).isPresent().get().satisfies(candidate -> {
            assertThat(candidate.kind()).isEqualTo(KnowledgeSearchKind.QUESTION);
            assertThat(candidate.id()).isEqualTo(42L);
            assertThat(candidate.title()).isEqualTo("JVM 内存模型");
            assertThat(candidate.breadcrumb()).isEqualTo("Java / JVM");
        });
        assertThat(repo.findQuestionById(99L)).isEmpty();
    }

    @Test
    void buildsBooleanModeQueryForValidTermsAndSkipsBoundaryTerms() {
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("redis", "持久化")))
                .isEqualTo("+" + '"' + "redis" + '"' + " +" + '"' + "持久化" + '"');
        // 单字符词不满足 ngram_token_size=2，平滑回退到纯文本 LIKE
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("a"))).isNull();
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("锁"))).isNull();
        // InnoDB 默认停用词跳过全文预过滤，防止漏召回
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("in", "the", "for"))).isNull();
        // 含特殊符号词跳过全文预过滤，但同查询中的合法词仍走全文索引
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("c++"))).isNull();
        assertThat(MyBatisKnowledgeSearchRepository.buildFullTextBooleanQuery(List.of("spring-boot", "redis")))
                .isEqualTo("+" + '"' + "redis" + '"');
    }

    @Test
    void skipsBatchBodyQueryForNullOrEmptyIds() {
        KnowledgeSearchMapper mapper = mock(KnowledgeSearchMapper.class);
        MyBatisKnowledgeSearchRepository repository = new MyBatisKnowledgeSearchRepository(mapper);
        assertThat(repository.findQuestionBodies(null)).isEmpty();
        assertThat(repository.findQuestionBodies(List.of())).isEmpty();
        verifyNoInteractions(mapper);
    }

    @Test
    void passesFullTextQueryAndEscapedPatternsToQuestionMapper() {
        KnowledgeSearchMapper mapper = mock(KnowledgeSearchMapper.class);
        when(mapper.searchQuestions(anyList(), any(), anyString(), anyInt())).thenReturn(List.of());
        MyBatisKnowledgeSearchRepository repository = new MyBatisKnowledgeSearchRepository(mapper);

        repository.search(KnowledgeSearchKind.QUESTION, List.of("100%", "redis"), "redis", 500);

        verify(mapper).searchQuestions(List.of("%100!%%", "%redis%"), "+\"redis\"", "redis", 500);
    }
}
