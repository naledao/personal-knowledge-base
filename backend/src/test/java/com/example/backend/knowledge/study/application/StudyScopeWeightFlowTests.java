package com.example.backend.knowledge.study.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategory;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryRepository;
import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.ScopeWeightSummary;
import com.example.backend.knowledge.study.domain.model.QuizPreparation;
import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import com.example.backend.knowledge.study.domain.repository.QuizScopeWeightRepository;
import com.example.backend.knowledge.study.domain.service.QuizScopeDrawDomainService;
import com.example.backend.knowledge.study.infrastructure.config.ConfigStudyProfileRepository;
import com.example.backend.knowledge.study.infrastructure.config.StudyGuidanceProperties;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 验证学习画像出题范围权重初始化、加权递增、指定方向联动、范围隔离、重置与画像编辑版本兼容性。 */
class StudyScopeWeightFlowTests {
    private InMemoryQuizScopeWeightRepository weightRepository;
    private StudyGuidanceApplicationService guidanceService;
    private StudyProfileManagementService managementService;

    @BeforeEach
    void setUp() {
        StudyGuidanceProperties props = new StudyGuidanceProperties();
        StudyGuidanceProperties.ProfileConfig cfg = new StudyGuidanceProperties.ProfileConfig();
        cfg.setProfileCode("demo");
        cfg.setName("测试画像");
        cfg.setDefaultProfile(true);
        cfg.setScopeSource("profile");
        cfg.setTopics(List.of("Redis", "MySQL", "JVM"));
        props.setProfiles(List.of(cfg));

        ConfigStudyProfileRepository profileRepo = new ConfigStudyProfileRepository(props);
        weightRepository = new InMemoryQuizScopeWeightRepository();
        QuizScopeDrawDomainService drawService = new QuizScopeDrawDomainService();
        KnowledgeCategoryRepository categoryRepo = mock(KnowledgeCategoryRepository.class);
        when(categoryRepo.findAll()).thenReturn(List.of(
                new KnowledgeCategory(1L, "后端", "", 1, null, null),
                new KnowledgeCategory(2L, "前端", "", 2, null, null)));
        KnowledgeTopicRepository topicRepo = mock(KnowledgeTopicRepository.class);
        when(topicRepo.findAll()).thenReturn(List.of());

        guidanceService = new StudyGuidanceApplicationService(
                profileRepo, drawService, mock(StudyPromptTemplateLoader.class),
                categoryRepo, topicRepo, null, mock(StudyAnswerSkills.class),
                mock(McpSetupRepository.class), weightRepository);
        managementService = new StudyProfileManagementService(
                profileRepo, weightRepository, categoryRepo, topicRepo, drawService);
    }

    @Test
    void initializesUniformWeightsIncrementsOnDrawAndPreservesEditRevision() {
        String revisionBefore = managementService.getEditSnapshot("demo").revision();
        ScopeWeightSummary initial = managementService.getScopeWeights("demo", "profile");
        assertThat(initial.totalCount()).isEqualTo(3);
        assertThat(initial.totalDraws()).isEqualTo(0);
        assertThat(initial.minWeight()).isEqualTo(1);
        assertThat(initial.maxWeight()).isEqualTo(1);
        assertThat(initial.items()).allSatisfy(item -> assertThat(item.weight()).isEqualTo(1));

        QuizPreparation first = guidanceService.prepareQuiz(null, "demo", "profile", false);
        assertThat(first.previousWeight()).isEqualTo(1);
        assertThat(first.currentWeight()).isEqualTo(2);
        // 抽题更新权重不会破坏编辑快照的乐观锁 revision
        assertThat(managementService.getEditSnapshot("demo").revision()).isEqualTo(revisionBefore);

        ScopeWeightSummary afterFirst = managementService.getScopeWeights("demo", "profile");
        assertThat(afterFirst.totalDraws()).isEqualTo(1);
        assertThat(afterFirst.minWeight()).isEqualTo(1);
        assertThat(afterFirst.maxWeight()).isEqualTo(2);
        // 权重最小项排在前面且抽中概率高于已抽中项
        assertThat(afterFirst.items().get(0).weight()).isEqualTo(1);
        assertThat(afterFirst.items().get(0).drawProbability())
                .isGreaterThan(afterFirst.items().get(2).drawProbability());
    }

    @Test
    void incrementsWeightWhenUserSpecifiesTopicInScopeAndIgnoresOutOfScope() {
        QuizPreparation hit = guidanceService.prepareQuiz("redis", "demo", "profile", false);
        assertThat(hit.userSpecified()).isTrue();
        assertThat(hit.previousWeight()).isEqualTo(1);
        assertThat(hit.currentWeight()).isEqualTo(2);

        QuizPreparation miss = guidanceService.prepareQuiz("Rust", "demo", "profile", false);
        assertThat(miss.hasWeightUpdate()).isFalse();

        ScopeWeightSummary summary = managementService.getScopeWeights("demo", "profile");
        assertThat(summary.totalDraws()).isEqualTo(1);
        assertThat(summary.items()).anyMatch(i -> i.topicName().equals("Redis") && i.weight() == 2 && i.drawCount() == 1);
        assertThat(summary.items()).noneMatch(i -> i.topicName().equals("Rust"));
    }

    @Test
    void isolatesScopeSourcesSyncsTopicChangesAndResetsWeights() {
        guidanceService.prepareQuiz(null, "demo", "profile", false);
        guidanceService.prepareQuiz(null, "demo", "kb_category", false);

        assertThat(managementService.getScopeWeights("demo", "profile").totalDraws()).isEqualTo(1);
        assertThat(managementService.getScopeWeights("demo", "kb_category").totalDraws()).isEqualTo(1);

        // 更新自定义大纲：移除 JVM，新增 Kafka
        managementService.save(new SaveStudyProfileCommand(
                "demo", "测试画像", true, "profile", List.of("Redis", "MySQL", "Kafka"), "", ""));
        ScopeWeightSummary synced = managementService.getScopeWeights("demo", "profile");
        assertThat(synced.items().stream().map(StudyProfileManagementService.ScopeWeightItem::topicName))
                .containsExactlyInAnyOrder("Redis", "MySQL", "Kafka");

        ScopeWeightSummary reset = managementService.resetScopeWeights("demo", "profile");
        assertThat(reset.totalDraws()).isEqualTo(0);
        assertThat(reset.maxWeight()).isEqualTo(1);
        // 重置 profile 不影响 kb_category 权重
        assertThat(managementService.getScopeWeights("demo", "kb_category").totalDraws()).isEqualTo(1);
    }

    /** 用于应用服务单测的内存版权重仓储。 */
    private static class InMemoryQuizScopeWeightRepository implements QuizScopeWeightRepository {
        private final Map<String, QuizScopeWeight> store = new LinkedHashMap<>();

        private static String key(String profileCode, QuizScopeSource source, String topic) {
            return profileCode.toLowerCase() + "|" + source.name() + "|" + topic;
        }

        @Override
        public List<QuizScopeWeight> findByProfileAndSource(String profileCode, QuizScopeSource scopeSource) {
            String prefix = profileCode.toLowerCase() + "|" + scopeSource.name() + "|";
            List<QuizScopeWeight> result = new ArrayList<>();
            for (Map.Entry<String, QuizScopeWeight> e : store.entrySet()) {
                if (e.getKey().startsWith(prefix)) {
                    result.add(e.getValue());
                }
            }
            return result;
        }

        @Override
        public void initializeMissing(String profileCode, QuizScopeSource scopeSource, Collection<String> topicNames) {
            for (String topic : topicNames) {
                store.putIfAbsent(key(profileCode, scopeSource, topic),
                        QuizScopeWeight.initial(profileCode, scopeSource, topic));
            }
        }

        @Override
        public void incrementWeight(String profileCode, QuizScopeSource scopeSource, String topicName, LocalDateTime drawnAt) {
            String k = key(profileCode, scopeSource, topicName);
            QuizScopeWeight old = store.getOrDefault(k, QuizScopeWeight.initial(profileCode, scopeSource, topicName));
            store.put(k, new QuizScopeWeight(
                    old.profileCode(), old.scopeSource(), old.topicName(),
                    old.weight() + 1, old.drawCount() + 1, drawnAt));
        }

        @Override
        public void resetWeights(String profileCode, QuizScopeSource scopeSource) {
            String prefix = profileCode.toLowerCase() + "|" + scopeSource.name() + "|";
            store.replaceAll((k, v) -> k.startsWith(prefix)
                    ? QuizScopeWeight.initial(v.profileCode(), v.scopeSource(), v.topicName())
                    : v);
        }

        @Override
        public void deleteRemovedTopics(String profileCode, QuizScopeSource scopeSource, Collection<String> activeTopics) {
            String prefix = profileCode.toLowerCase() + "|" + scopeSource.name() + "|";
            Set<String> keep = activeTopics.stream().collect(Collectors.toSet());
            store.entrySet().removeIf(e -> e.getKey().startsWith(prefix) && !keep.contains(e.getValue().topicName()));
        }

        @Override
        public void deleteByProfileCode(String profileCode) {
            String prefix = profileCode.toLowerCase() + "|";
            store.keySet().removeIf(k -> k.startsWith(prefix));
        }
    }
}