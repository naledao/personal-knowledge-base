package com.example.backend.knowledge.study.application;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategory;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryRepository;
import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.model.WeightedTopicCandidate;
import com.example.backend.knowledge.study.domain.repository.QuizScopeWeightRepository;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import com.example.backend.knowledge.study.domain.service.QuizScopeDrawDomainService;
import com.example.backend.knowledge.topic.domain.model.KnowledgeTopic;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 学习画像管理应用服务：负责画像详情查询、新建/更新、切换默认画像、删除以及出题范围权重查询与重置。
 */
@Service
public class StudyProfileManagementService {
    private final StudyProfileRepository profileRepository;
    private final QuizScopeWeightRepository weightRepository;
    private final KnowledgeCategoryRepository categoryRepository;
    private final KnowledgeTopicRepository topicRepository;
    private final QuizScopeDrawDomainService drawDomainService;

    /** 兼容旧单测的单参构造器。 */
    public StudyProfileManagementService(StudyProfileRepository profileRepository) {
        this(profileRepository, null, null, null, new QuizScopeDrawDomainService());
    }

    @Autowired
    public StudyProfileManagementService(
            StudyProfileRepository profileRepository,
            QuizScopeWeightRepository weightRepository,
            KnowledgeCategoryRepository categoryRepository,
            KnowledgeTopicRepository topicRepository,
            QuizScopeDrawDomainService drawDomainService) {
        this.profileRepository = profileRepository;
        this.weightRepository = weightRepository;
        this.categoryRepository = categoryRepository;
        this.topicRepository = topicRepository;
        this.drawDomainService = drawDomainService == null ? new QuizScopeDrawDomainService() : drawDomainService;
    }

    /** 面向前端设置页与 MCP 详情工具的完整画像视图。 */
    public record StudyProfileDetail(
            String profileCode,
            String name,
            boolean isDefault,
            String scopeSource,
            List<String> topics,
            String techStackRule,
            String explainStyleRule,
            String quizPhrasingPreference,
            String postQuizAction) {
        public StudyProfileDetail(String profileCode, String name, boolean isDefault, String scopeSource,
                List<String> topics, String techStackRule, String explainStyleRule) {
            this(profileCode, name, isDefault, scopeSource, topics, techStackRule, explainStyleRule, null, null);
        }
    }

    /** 新建或更新学习画像的命令对象。 */
    public record SaveStudyProfileCommand(
            String profileCode,
            String name,
            Boolean isDefault,
            String scopeSource,
            List<String> topics,
            String techStackRule,
            String explainStyleRule,
            String quizPhrasingPreference,
            String postQuizAction) {
        public SaveStudyProfileCommand(String profileCode, String name, Boolean isDefault, String scopeSource,
                List<String> topics, String techStackRule, String explainStyleRule) {
            this(profileCode, name, isDefault, scopeSource, topics, techStackRule, explainStyleRule, null, null);
        }
    }

    /** 日常局部编辑使用的快照与版本对象。 */
    public record StudyProfileEditSnapshot(StudyProfileDetail profile, String revision) { }

    /** 单个出题范围条目的权重与实时抽中概率视图。 */
    public record ScopeWeightItem(
            String topicName,
            int weight,
            int drawCount,
            double drawProbability,
            LocalDateTime lastDrawnAt) {
    }

    /** 指定学习画像出题范围的权重分布与统计摘要视图。 */
    public record ScopeWeightSummary(
            String profileCode,
            String scopeSource,
            int totalCount,
            int totalDraws,
            int minWeight,
            int maxWeight,
            List<ScopeWeightItem> items) {
    }

    /** 在设置事务内锁住画像，随后核对基线并提交修改。 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockProfilesForSetup() {
        profileRepository.lockForSetup();
    }

    /** 查询全部学习画像完整详情。 */
    public List<StudyProfileDetail> listDetails() {
        return profileRepository.findAll().stream().map(this::toDetail).toList();
    }

    /** 查询指定画像完整详情，未传 profileCode 时返回默认画像。 */
    public StudyProfileDetail getDetail(String profileCode) {
        return toDetail(resolveProfile(profileCode));
    }

    /** 新建或更新学习画像，并同步维护自定义大纲条目的初始权重与清理移除项。 */
    @Transactional
    public StudyProfileDetail save(SaveStudyProfileCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("学习画像请求体不能为空");
        }
        // 未提供的出题设置保留原画像值，新建画像默认留空。
        profileRepository.lockForSetup();
        StudyProfile existing = command.profileCode() == null || command.profileCode().isBlank() ? null
                : profileRepository.findByCode(command.profileCode().trim()).orElse(null);
        boolean isDefault = Boolean.TRUE.equals(command.isDefault());
        if (command.isDefault() == null && command.profileCode() != null && !command.profileCode().isBlank()) {
            isDefault = profileRepository.findByCode(command.profileCode().trim())
                    .map(StudyProfile::isDefault)
                    .orElse(false);
        }
        StudyProfile profile = new StudyProfile(
                command.profileCode(),
                command.name(),
                isDefault,
                QuizScopeSource.fromValue(command.scopeSource()),
                command.topics(),
                command.techStackRule(),
                command.explainStyleRule(),
                command.quizPhrasingPreference() == null && existing != null ? existing.quizPhrasingPreference() : command.quizPhrasingPreference(),
                command.postQuizAction() == null && existing != null ? existing.postQuizAction() : command.postQuizAction());
        StudyProfile saved = profileRepository.save(profile);
        syncProfileTopicWeights(saved);
        return toDetail(saved);
    }

    /** 将指定画像设为默认激活画像。 */
    @Transactional
    public StudyProfileDetail setDefault(String profileCode) {
        return toDetail(profileRepository.setDefault(profileCode));
    }

    /** 删除指定学习画像（至少保留一个画像），并级联清理其出题范围权重记录。 */
    @Transactional
    public void delete(String profileCode) {
        profileRepository.deleteByCode(profileCode);
        if (weightRepository != null && profileCode != null && !profileCode.isBlank()) {
            weightRepository.deleteByProfileCode(profileCode.trim());
        }
    }

    /** 返回日常编辑的画像快照及版本，局部更新时用该版本避免覆盖并发改动。 */
    public StudyProfileEditSnapshot getEditSnapshot(String profileCode) {
        StudyProfileDetail profile = getDetail(profileCode);
        return new StudyProfileEditSnapshot(profile, revision(profile));
    }

    /** 仅更新指定字段；null 保留，空文本或空数组表示明确清空。 */
    @Transactional
    public StudyProfileEditSnapshot patch(String profileCode, String expectedRevision, String name,
            String scopeSource, List<String> topics, String techStackRule, String explainStyleRule,
            String quizPhrasingPreference,
            String postQuizAction) {
        if (expectedRevision == null || expectedRevision.isBlank()) {
            throw new IllegalArgumentException("缺少画像版本，请先读取学习画像再确认修改");
        }
        profileRepository.lockForSetup();
        StudyProfileEditSnapshot before = getEditSnapshot(profileCode);
        if (!before.revision().equals(expectedRevision)) {
            throw new IllegalArgumentException("STUDY_PROFILE_CONFLICT: 学习画像已变化，请重新读取并确认");
        }
        StudyProfileDetail current = before.profile();
        StudyProfile next = new StudyProfile(current.profileCode(), name == null ? current.name() : name,
                current.isDefault(), QuizScopeSource.fromValue(scopeSource == null ? current.scopeSource() : scopeSource),
                topics == null ? current.topics() : topics,
                techStackRule == null ? current.techStackRule() : techStackRule,
                explainStyleRule == null ? current.explainStyleRule() : explainStyleRule,
                quizPhrasingPreference == null ? current.quizPhrasingPreference() : quizPhrasingPreference,
                postQuizAction == null ? current.postQuizAction() : postQuizAction);
        if (next.scopeSource() == QuizScopeSource.PROFILE && next.topics().isEmpty()) {
            throw new IllegalArgumentException("使用自定义大纲出题时，需要至少一项大纲");
        }
        StudyProfile persisted = profileRepository.save(next);
        syncProfileTopicWeights(persisted);
        StudyProfileDetail saved = toDetail(persisted);
        return new StudyProfileEditSnapshot(saved, revision(saved));
    }

    /**
     * 查询指定学习画像与范围来源下的全部出题权重分布与实时理论抽中概率。
     * 若有新范围项尚未初始化，会自动惰性初始化为初始权重 1。
     */
    @Transactional
    public ScopeWeightSummary getScopeWeights(String profileCode, String scopeSource) {
        StudyProfile profile = resolveProfile(profileCode);
        QuizScopeSource effectiveSource = (scopeSource == null || scopeSource.isBlank())
                ? profile.scopeSource()
                : QuizScopeSource.fromValue(scopeSource);
        List<String> candidates = resolveActiveCandidates(profile, effectiveSource);
        if (candidates.isEmpty()) {
            return new ScopeWeightSummary(profile.profileCode(), effectiveSource.code(), 0, 0, 0, 0, List.of());
        }
        if (weightRepository != null) {
            weightRepository.initializeMissing(profile.profileCode(), effectiveSource, candidates);
        }
        Map<String, QuizScopeWeight> persisted = new LinkedHashMap<>();
        if (weightRepository != null) {
            for (QuizScopeWeight row : weightRepository.findByProfileAndSource(profile.profileCode(), effectiveSource)) {
                persisted.putIfAbsent(row.topicName(), row);
            }
        }
        List<QuizScopeWeight> orderedWeights = new ArrayList<>(candidates.size());
        for (String topic : candidates) {
            QuizScopeWeight found = persisted.get(topic);
            orderedWeights.add(found != null ? found : QuizScopeWeight.initial(profile.profileCode(), effectiveSource, topic));
        }
        List<WeightedTopicCandidate> evaluated = drawDomainService.evaluateProbabilities(orderedWeights);
        // 默认按权重升序（低权重优先、抽中概率高优先）展示，权重相同时保留大纲原顺序
        List<ScopeWeightItem> items = evaluated.stream()
                .sorted(Comparator.comparingInt(WeightedTopicCandidate::weight))
                .map(c -> new ScopeWeightItem(c.topicName(), c.weight(), c.drawCount(), c.drawProbability(), c.lastDrawnAt()))
                .toList();
        int totalDraws = items.stream().mapToInt(ScopeWeightItem::drawCount).sum();
        int minWeight = items.stream().mapToInt(ScopeWeightItem::weight).min().orElse(0);
        int maxWeight = items.stream().mapToInt(ScopeWeightItem::weight).max().orElse(0);
        return new ScopeWeightSummary(
                profile.profileCode(),
                effectiveSource.code(),
                items.size(),
                totalDraws,
                minWeight,
                maxWeight,
                items);
    }

    /**
     * 将指定学习画像与范围来源下的全部出题权重重置为初始值 1（抽中次数归零），并返回最新分布。
     */
    @Transactional
    public ScopeWeightSummary resetScopeWeights(String profileCode, String scopeSource) {
        StudyProfile profile = resolveProfile(profileCode);
        QuizScopeSource effectiveSource = (scopeSource == null || scopeSource.isBlank())
                ? profile.scopeSource()
                : QuizScopeSource.fromValue(scopeSource);
        if (weightRepository != null) {
            weightRepository.resetWeights(profile.profileCode(), effectiveSource);
        }
        return getScopeWeights(profile.profileCode(), effectiveSource.code());
    }

    private StudyProfile resolveProfile(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return profileRepository.findDefault();
        }
        return profileRepository.findByCode(profileCode)
                .orElseThrow(() -> new IllegalArgumentException("未找到学习画像: " + profileCode.trim()));
    }

    private void syncProfileTopicWeights(StudyProfile profile) {
        if (weightRepository == null || profile == null) {
            return;
        }
        List<String> topics = drawDomainService.normalizeCandidates(profile.topics());
        weightRepository.deleteRemovedTopics(profile.profileCode(), QuizScopeSource.PROFILE, topics);
        if (!topics.isEmpty()) {
            weightRepository.initializeMissing(profile.profileCode(), QuizScopeSource.PROFILE, topics);
        }
    }

    private List<String> resolveActiveCandidates(StudyProfile profile, QuizScopeSource source) {
        return switch (source) {
            case PROFILE -> drawDomainService.normalizeCandidates(profile.topics());
            case KB_CATEGORY -> categoryRepository == null ? List.of()
                    : drawDomainService.normalizeCandidates(categoryRepository.findAll().stream()
                            .map(KnowledgeCategory::name).toList());
            case KB_TOPIC -> topicRepository == null ? List.of()
                    : drawDomainService.normalizeCandidates(topicRepository.findAll().stream()
                            .map(KnowledgeTopic::title).toList());
        };
    }

    private static String revision(StudyProfileDetail profile) {
        try {
            byte[] payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(profile);
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("无法生成学习画像版本", ex);
        }
    }

    private StudyProfileDetail toDetail(StudyProfile profile) {
        return new StudyProfileDetail(
                profile.profileCode(),
                profile.name(),
                profile.isDefault(),
                profile.scopeSource().code(),
                profile.topics(),
                profile.techStackRule(),
                profile.explainStyleRule(),
                profile.quizPhrasingPreference(),
                profile.postQuizAction());
    }
}