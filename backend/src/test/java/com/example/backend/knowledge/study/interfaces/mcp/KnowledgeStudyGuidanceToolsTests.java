package com.example.backend.knowledge.study.interfaces.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategory;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryRepository;
import com.example.backend.knowledge.search.application.KnowledgeSearchResult;
import com.example.backend.knowledge.search.application.KnowledgeSearchService;
import com.example.backend.knowledge.study.application.StudyGuidanceApplicationService;
import com.example.backend.knowledge.study.application.StudyGuidanceApplicationService.StudyProfileSummary;
import com.example.backend.knowledge.study.application.StudyPromptTemplateLoader;
import com.example.backend.knowledge.study.domain.service.QuizScopeDrawDomainService;
import com.example.backend.knowledge.study.infrastructure.config.ConfigStudyProfileRepository;
import com.example.backend.knowledge.study.infrastructure.config.StudyGuidanceProperties;
import com.example.backend.knowledge.topic.domain.model.KnowledgeTopic;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 验证学习与出题引导 MCP 工具及提示词的定向出题、随机抽选、动态范围、去重摘要与解答规范渲染。 */
class KnowledgeStudyGuidanceToolsTests {
    private final StudyPromptTemplateLoader templateLoader = new StudyPromptTemplateLoader();
    private final QuizScopeDrawDomainService drawDomainService = new QuizScopeDrawDomainService();

    @Test
    void preparesQuizForUserSpecifiedTopicWithDeduplicationHints() {
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);

        when(searchService.search("Redis", "question", 1, 6)).thenReturn(new KnowledgeSearchResult(
                "Redis", "keyword", List.of("redis"), "question", 1, 6, 1, 1,
                new KnowledgeSearchResult.Counts(1, 0, 0, 1), false,
                List.of(new KnowledgeSearchResult.Hit(
                        "question", 10L,
                        "<!DOCTYPE html><html><head><style>body{color:#111;}</style></head><body><h2>Redis 缓存穿透与布隆过滤器</h2></body></html>",
                        "摘要", "后端 > Redis", false, 100))));

        KnowledgeStudyGuidanceTools tools = createTools(categoryRepo, topicRepo, searchService);
        String result = tools.prepareQuizQuestion("Redis", null, null, true);

        assertThat(result).contains("**Redis**", "用户指定方向", "Redis 缓存穿透与布隆过滤器", "绝不输出任何答案");
        verifyNoInteractions(categoryRepo, topicRepo);
    }

    @Test
    void drawsFromFallbackProfileTopicsAndSkipsHintsWhenDisabled() {
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);

        KnowledgeStudyGuidanceTools tools = createTools(categoryRepo, topicRepo, searchService);
        String result = tools.prepareQuizQuestion(null, null, "profile", false);

        assertThat(result).contains("java-fullstack-interview", "候选总数 58 项", "只输出题目本身");
        verifyNoInteractions(searchService, categoryRepo, topicRepo);
    }

    @Test
    void drawsFromKbCategoryAndKbTopicScopes() {
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);

        LocalDateTime now = LocalDateTime.now();
        when(categoryRepo.findAll()).thenReturn(List.of(
                new KnowledgeCategory(1L, "分布式缓存", null, 1, now, now)));
        when(topicRepo.findAll()).thenReturn(List.of(
                new KnowledgeTopic(2L, 1L, "JVM 类加载机制", null, 1, now, now)));

        KnowledgeStudyGuidanceTools tools = createTools(categoryRepo, topicRepo, searchService);

        String catResult = tools.prepareQuizQuestion(null, null, "kb_category", false);
        assertThat(catResult).contains("**分布式缓存**", "kb_category", "候选总数 1 项");

        String topicResult = tools.prepareQuizQuestion(null, null, "kb_topic", false);
        assertThat(topicResult).contains("**JVM 类加载机制**", "kb_topic", "候选总数 1 项");

        verify(categoryRepo).findAll();
        verify(topicRepo).findAll();
    }

    @Test
    void rendersExplainRulesAndListsProfilesAndPrompts() {
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);

        KnowledgeStudyGuidanceTools tools = createTools(categoryRepo, topicRepo, searchService);

        String explain = tools.getAnswerExplainRules(null);
        assertThat(explain).contains("java-fullstack-interview", "Java 生态", "Vue 生态", "直觉类比");
        assertThat(explain).doesNotContain("/root/.gemini", "agy mcp");

        List<StudyProfileSummary> profiles = tools.listStudyProfiles();
        assertThat(profiles).hasSize(1);
        assertThat(profiles.get(0).profileCode()).isEqualTo("java-fullstack-interview");
        assertThat(profiles.get(0).topicCount()).isEqualTo(58);

        GetPromptResult quizPrompt = tools.quizQuestionPrompt("MySQL", null);
        assertThat(quizPrompt.messages()).hasSize(1);
        assertThat(((TextContent) quizPrompt.messages().get(0).content()).text()).contains("**MySQL**");

        GetPromptResult explainPrompt = tools.explainAnswerPrompt(null);
        assertThat(explainPrompt.messages()).hasSize(1);
        assertThat(((TextContent) explainPrompt.messages().get(0).content()).text()).contains("Java 生态");

        assertThatThrownBy(() -> tools.getAnswerExplainRules("missing-profile"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static com.example.backend.knowledge.study.application.StudyAnswerSkills testAnswerSkills() {
        try {
            return new com.example.backend.knowledge.study.application.StudyAnswerSkills();
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    @Test
    void appendsConfiguredPostQuizActionAndOmitsSectionWhenBlank() {
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);

        KnowledgeStudyGuidanceTools defaultTools = createTools(categoryRepo, topicRepo, searchService, null, null);
        String withoutAction = defaultTools.prepareQuizQuestion("Redis", null, null, false);
        assertThat(withoutAction).doesNotContain("出题后动作", "出题表述偏好");

        KnowledgeStudyGuidanceTools configuredTools = createTools(categoryRepo, topicRepo, searchService,
                "出题完成后请调用通知工具发送题目摘要给用户", "请用简洁干练的面试官口吻直接提问");
        String withAction = configuredTools.prepareQuizQuestion("Redis", "java-fullstack-interview", null, false);
        assertThat(configuredTools.prepareQuizQuestion("Redis", null, null, false)).isEqualTo(withAction);
        assertThat(withAction).contains(
                "## 出题表述偏好（已配置）", "请用简洁干练的面试官口吻直接提问",
                "## 出题后动作（已配置）", "出题完成后请调用通知工具发送题目摘要给用户", "绝不输出任何答案");
    }

    private KnowledgeStudyGuidanceTools createTools(
            KnowledgeCategoryRepository categoryRepo,
            KnowledgeTopicRepository topicRepo,
            KnowledgeSearchService searchService) {
        return createTools(categoryRepo, topicRepo, searchService, null, null);
    }

    private KnowledgeStudyGuidanceTools createTools(
            KnowledgeCategoryRepository categoryRepo,
            KnowledgeTopicRepository topicRepo,
            KnowledgeSearchService searchService,
            String postQuizAction,
            String quizPhrasingPreference) {
        var configRepo = new ConfigStudyProfileRepository(new StudyGuidanceProperties());
        var profileRepo = org.mockito.Mockito.mock(com.example.backend.knowledge.study.domain.repository.StudyProfileRepository.class);
        var original = configRepo.findDefault();
        var configured = new com.example.backend.knowledge.study.domain.model.StudyProfile(original.profileCode(), original.name(), true,
                original.scopeSource(), original.topics(), original.techStackRule(), original.explainStyleRule(), quizPhrasingPreference, postQuizAction);
        org.mockito.Mockito.when(profileRepo.findDefault()).thenReturn(configured);
        org.mockito.Mockito.when(profileRepo.findAll()).thenReturn(configRepo.findAll());
        org.mockito.Mockito.when(profileRepo.findByCode(org.mockito.ArgumentMatchers.anyString())).thenAnswer(inv -> {
            String code = inv.getArgument(0);
            return configured.profileCode().equalsIgnoreCase(code) ? java.util.Optional.of(configured) : configRepo.findByCode(code);
        });
        var setup = org.mockito.Mockito.mock(com.example.backend.knowledge.setup.domain.McpSetupRepository.class);
        org.mockito.Mockito.when(setup.read()).thenReturn(
                new com.example.backend.knowledge.setup.domain.McpSetupState(
                        0, 1, 1L, null, null, null, "eli5", "standard", null, null));
        StudyGuidanceApplicationService appService = new StudyGuidanceApplicationService(
                profileRepo, drawDomainService, templateLoader, categoryRepo, topicRepo, searchService,
                testAnswerSkills(), setup);
        return new KnowledgeStudyGuidanceTools(appService);
    }
}
