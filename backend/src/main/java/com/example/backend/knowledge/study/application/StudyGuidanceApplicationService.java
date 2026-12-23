package com.example.backend.knowledge.study.application;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategory;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryRepository;
import com.example.backend.knowledge.search.application.KnowledgeSearchResult;
import com.example.backend.knowledge.search.application.KnowledgeSearchService;
import com.example.backend.knowledge.study.domain.model.QuizPreparation;
import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.repository.QuizScopeWeightRepository;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import com.example.backend.knowledge.study.domain.service.QuizScopeDrawDomainService;
import com.example.backend.knowledge.topic.domain.model.KnowledgeTopic;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 学习与出题引导应用服务：负责编排学习画像解析、方案 B 反比加权随机抽选、权重递增持久化、已有条目去重提示以及规则模板渲染。
 */
@Service
public class StudyGuidanceApplicationService {
    private static final int MAX_EXISTING_HINTS = 6;
    private static final int MAX_TITLE_PREVIEW_LENGTH = 80;
    private static final int MAX_SCOPE_PREVIEW_ITEMS = 15;
    private static final Pattern STYLE_OR_SCRIPT_PATTERN = Pattern.compile("(?is)<(style|script)[^>]*>.*?</\\1>");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    private final StudyProfileRepository profileRepository;
    private final QuizScopeDrawDomainService drawDomainService;
    private final StudyPromptTemplateLoader templateLoader;
    private final KnowledgeCategoryRepository categoryRepository;
    private final KnowledgeTopicRepository topicRepository;
    private final KnowledgeSearchService searchService;
    private final StudyAnswerSkills answerSkills;
    private final com.example.backend.knowledge.setup.domain.McpSetupRepository setupRepository;
    private final QuizScopeWeightRepository weightRepository;

    /** 兼容历史测试的 8 参数构造器（无权重仓储时自动退化为等权抽选）。 */
    public StudyGuidanceApplicationService(
            StudyProfileRepository profileRepository,
            QuizScopeDrawDomainService drawDomainService,
            StudyPromptTemplateLoader templateLoader,
            KnowledgeCategoryRepository categoryRepository,
            KnowledgeTopicRepository topicRepository,
            KnowledgeSearchService searchService,
            StudyAnswerSkills answerSkills,
            com.example.backend.knowledge.setup.domain.McpSetupRepository setupRepository) {
        this(profileRepository, drawDomainService, templateLoader, categoryRepository,
                topicRepository, searchService, answerSkills, setupRepository, null);
    }

    @Autowired
    public StudyGuidanceApplicationService(
            StudyProfileRepository profileRepository,
            QuizScopeDrawDomainService drawDomainService,
            StudyPromptTemplateLoader templateLoader,
            KnowledgeCategoryRepository categoryRepository,
            KnowledgeTopicRepository topicRepository,
            KnowledgeSearchService searchService,
            StudyAnswerSkills answerSkills,
            com.example.backend.knowledge.setup.domain.McpSetupRepository setupRepository,
            QuizScopeWeightRepository weightRepository) {
        this.profileRepository = profileRepository;
        this.drawDomainService = drawDomainService;
        this.templateLoader = templateLoader;
        this.categoryRepository = categoryRepository;
        this.topicRepository = topicRepository;
        this.searchService = searchService;
        this.answerSkills = answerSkills;
        this.setupRepository = setupRepository;
        this.weightRepository = weightRepository;
    }

    /** 面向 MCP 查询工具的学习画像摘要视图。 */
    public record StudyProfileSummary(
            String profileCode,
            String name,
            boolean isDefault,
            String scopeSource,
            String techStackRule,
            int topicCount,
            List<String> topicsPreview) {
    }

    /**
     * 准备单次出题引导文本：确定画像与方向，更新出题范围权重，查询已有条目去重提示，并拼接出题红线。
     */
    @Transactional
    public String prepareQuizGuidance(String topic, String profileCode, String scopeSource, Boolean includeExistingHints) {
        StudyProfile profile = resolveProfile(profileCode);
        QuizPreparation preparation = prepareQuizForProfile(topic, profile, scopeSource, includeExistingHints);
        return renderQuizGuidance(preparation, profile);
    }

    /**
     * 执行出题方向抽选、权重递增持久化与去重查询，返回结构化准备结果。
     */
    @Transactional
    public QuizPreparation prepareQuiz(String topic, String profileCode, String scopeSource, Boolean includeExistingHints) {
        return prepareQuizForProfile(topic, resolveProfile(profileCode), scopeSource, includeExistingHints);
    }

    /** 使用已解析的画像准备出题参数，保证抽题与引导文本使用同一份配置。 */
    private QuizPreparation prepareQuizForProfile(String topic, StudyProfile profile, String scopeSource, Boolean includeExistingHints) {
        QuizScopeSource effectiveSource = (scopeSource == null || scopeSource.isBlank())
                ? profile.scopeSource()
                : QuizScopeSource.fromValue(scopeSource);

        boolean userSpecified = topic != null && !topic.isBlank();
        String selectedTopic;
        int candidateCount;
        Integer previousWeight = null;
        Integer currentWeight = null;

        if (userSpecified) {
            selectedTopic = topic.trim();
            candidateCount = 1;
            // 用户显式指定方向时，若命中当前出题范围候选集则同步累加权重，保持随机复习节奏准确
            if (weightRepository != null) {
                List<String> candidates = tryResolveCandidates(profile, effectiveSource);
                String matched = matchCandidate(candidates, selectedTopic);
                if (matched != null) {
                    weightRepository.initializeMissing(profile.profileCode(), effectiveSource, candidates);
                    int before = findTopicWeight(profile.profileCode(), effectiveSource, matched);
                    weightRepository.incrementWeight(profile.profileCode(), effectiveSource, matched, LocalDateTime.now());
                    previousWeight = before;
                    currentWeight = before + 1;
                }
            }
        } else {
            List<String> candidates = drawDomainService.normalizeCandidates(resolveCandidates(profile, effectiveSource));
            if (weightRepository != null) {
                weightRepository.initializeMissing(profile.profileCode(), effectiveSource, candidates);
                List<QuizScopeWeight> weightedList = loadOrderedWeights(profile.profileCode(), effectiveSource, candidates);
                QuizScopeDrawDomainService.WeightedDrawResult drawResult = drawDomainService.drawWeighted(weightedList);
                selectedTopic = drawResult.selectedTopic();
                candidateCount = drawResult.candidateCount();
                weightRepository.incrementWeight(profile.profileCode(), effectiveSource, selectedTopic, LocalDateTime.now());
                previousWeight = drawResult.previousWeight();
                currentWeight = drawResult.previousWeight() + 1;
            } else {
                QuizScopeDrawDomainService.DrawResult drawResult = drawDomainService.draw(candidates);
                selectedTopic = drawResult.selectedTopic();
                candidateCount = drawResult.candidateCount();
            }
        }

        boolean shouldQueryHints = includeExistingHints == null || includeExistingHints;
        List<String> existingTitles = shouldQueryHints ? findExistingTitleHints(selectedTopic) : List.of();
        return new QuizPreparation(
                profile.profileCode(),
                profile.name(),
                effectiveSource,
                selectedTopic,
                userSpecified,
                candidateCount,
                existingTitles,
                previousWeight,
                currentWeight);
    }

    /**
     * 获取并渲染当前学习画像对应的解答与通俗图解讲解规范。
     */
    public String getAnswerExplainRules(String profileCode) {
        StudyProfile profile = resolveProfile(profileCode);
        String techStack = profile.techStackRule().isEmpty()
                ? "未限定特定技术栈，请结合题目或场景选择最合适的主流技术方案。"
                : profile.techStackRule();
        String explainStyle = profile.explainStyleRule().isEmpty()
                ? "未另设偏好，按当前解答 Skill 的指引讲解。"
                : profile.explainStyleRule();
        String scopeSummary = buildScopeSummary(profile);

        var settings = setupRepository.read();
        var mode = StudyAnswerMode.effective(settings.answerMode(), settings.answerPrompt());
        var skill = answerSkills.get(answerSkills.effectiveCode(settings.answerSkillCode()));
        return templateLoader.explainRulesTemplate()
                .replace("{{answerModeName}}", mode.label())
                .replace("{{answerModeCode}}", mode.code())
                .replace("{{answerModeInstructions}}", mode.instruction())
                .replace("{{answerSkillName}}", skill.skill().name())
                .replace("{{answerSkillCode}}", skill.skill().code())
                .replace("{{answerSkillInstructions}}", skill.instructions())
                .replace("{{profileName}}", profile.name())
                .replace("{{profileCode}}", profile.profileCode())
                .replace("{{techStackRule}}", techStack)
                .replace("{{explainStyleRule}}", explainStyle)
                .replace("{{scopeSummary}}", scopeSummary)
                .replace("{{answerCustomPrompt}}", mode == StudyAnswerMode.CUSTOM
                        ? settings.answerPrompt() : "未额外指定，按上面的主回答模式执行。");
    }

    /** 查询发布目录，可供只支持 MCP Tools 的 Agent 发现。 */
    public List<StudyAnswerSkills.Summary> listAnswerSkills() {
        return answerSkills.list();
    }

    /** 省略名称时读取服务端当前生效的默认项，不读取草稿。 */
    public StudyAnswerSkills.LoadedSkill getAnswerSkill(String code) {
        String selected = code == null || code.isBlank()
                ? answerSkills.effectiveCode(setupRepository.read().answerSkillCode()) : code.trim();
        return answerSkills.get(selected);
    }

    /**
     * 查询全部可用学习画像摘要列表。
     */
    public List<StudyProfileSummary> listStudyProfiles() {
        return profileRepository.findAll().stream()
                .map(profile -> new StudyProfileSummary(
                        profile.profileCode(),
                        profile.name(),
                        profile.isDefault(),
                        profile.scopeSource().code(),
                        profile.techStackRule(),
                        profile.topics().size(),
                        profile.topics().stream().limit(10).toList()))
                .toList();
    }

    private StudyProfile resolveProfile(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return profileRepository.findDefault();
        }
        return profileRepository.findByCode(profileCode)
                .orElseThrow(() -> new IllegalArgumentException("未找到学习画像: " + profileCode.trim()));
    }

    private List<String> resolveCandidates(StudyProfile profile, QuizScopeSource source) {
        return switch (source) {
            case PROFILE -> {
                if (profile.topics().isEmpty()) {
                    throw new IllegalStateException("学习画像 " + profile.profileCode() + " 未配置出题范围条目");
                }
                yield profile.topics();
            }
            case KB_CATEGORY -> {
                List<String> names = categoryRepository.findAll().stream()
                        .map(KnowledgeCategory::name)
                        .toList();
                if (names.isEmpty()) {
                    throw new IllegalStateException("知识库当前暂无可用分类，无法按 kb_category 模式抽题");
                }
                yield names;
            }
            case KB_TOPIC -> {
                List<String> titles = topicRepository.findAll().stream()
                        .map(KnowledgeTopic::title)
                        .toList();
                if (titles.isEmpty()) {
                    throw new IllegalStateException("知识库当前暂无可用专题，无法按 kb_topic 模式抽题");
                }
                yield titles;
            }
        };
    }

    private List<String> tryResolveCandidates(StudyProfile profile, QuizScopeSource source) {
        try {
            return drawDomainService.normalizeCandidates(resolveCandidates(profile, source));
        } catch (IllegalStateException ex) {
            return List.of();
        }
    }

    private String matchCandidate(List<String> candidates, String specifiedTopic) {
        if (candidates == null || candidates.isEmpty() || specifiedTopic == null || specifiedTopic.isBlank()) {
            return null;
        }
        String target = specifiedTopic.trim();
        for (String candidate : candidates) {
            if (candidate.equals(target)) {
                return candidate;
            }
        }
        for (String candidate : candidates) {
            if (candidate.equalsIgnoreCase(target)) {
                return candidate;
            }
        }
        return null;
    }

    private List<QuizScopeWeight> loadOrderedWeights(String profileCode, QuizScopeSource source, List<String> candidates) {
        Map<String, QuizScopeWeight> persisted = new LinkedHashMap<>();
        for (QuizScopeWeight row : weightRepository.findByProfileAndSource(profileCode, source)) {
            persisted.putIfAbsent(row.topicName(), row);
        }
        List<QuizScopeWeight> ordered = new ArrayList<>(candidates.size());
        for (String topic : candidates) {
            QuizScopeWeight found = persisted.get(topic);
            ordered.add(found != null ? found : QuizScopeWeight.initial(profileCode, source, topic));
        }
        return ordered;
    }

    private int findTopicWeight(String profileCode, QuizScopeSource source, String topicName) {
        return weightRepository.findByProfileAndSource(profileCode, source).stream()
                .filter(row -> row.topicName().equals(topicName))
                .map(QuizScopeWeight::weight)
                .findFirst()
                .orElse(QuizScopeWeight.initial(profileCode, source, topicName).weight());
    }

    private List<String> findExistingTitleHints(String selectedTopic) {
        if (searchService == null || selectedTopic == null || selectedTopic.isBlank()) {
            return List.of();
        }
        String keyword = selectedTopic.trim();
        if (keyword.length() > KnowledgeSearchService.MAX_KEYWORD_LENGTH) {
            keyword = keyword.substring(0, KnowledgeSearchService.MAX_KEYWORD_LENGTH).trim();
        }
        if (keyword.isEmpty()) {
            return List.of();
        }
        try {
            KnowledgeSearchResult result = searchService.search(keyword, "question", 1, MAX_EXISTING_HINTS);
            if (result == null || result.items() == null || result.items().isEmpty()) {
                return List.of();
            }
            return result.items().stream()
                    .map(KnowledgeSearchResult.Hit::title)
                    .map(this::toPlainTitlePreview)
                    .filter(title -> !title.isEmpty())
                    .distinct()
                    .limit(MAX_EXISTING_HINTS)
                    .toList();
        } catch (RuntimeException ex) {
            // 去重提示仅作参考，搜索异常时不影响主流程出题
            return List.of();
        }
    }

    private String toPlainTitlePreview(String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            return "";
        }
        String cleaned = STYLE_OR_SCRIPT_PATTERN.matcher(rawTitle).replaceAll(" ");
        cleaned = HTML_TAG_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = WHITESPACE_PATTERN.matcher(cleaned).replaceAll(" ").trim();
        if (cleaned.length() > MAX_TITLE_PREVIEW_LENGTH) {
            return cleaned.substring(0, MAX_TITLE_PREVIEW_LENGTH) + "...";
        }
        return cleaned;
    }

    private String buildScopeSummary(StudyProfile profile) {
        if (profile.scopeSource() == QuizScopeSource.KB_CATEGORY) {
            return "优先使用知识库现有分类体系内的技术栈。";
        }
        if (profile.scopeSource() == QuizScopeSource.KB_TOPIC) {
            return "优先使用知识库现有专题体系内的技术栈。";
        }
        List<String> topics = profile.topics();
        if (topics.isEmpty()) {
            return "当前画像未限定固定大纲，按具体场景选择主流方案。";
        }
        String preview = String.join("、", topics.stream().limit(MAX_SCOPE_PREVIEW_ITEMS).toList());
        if (topics.size() > MAX_SCOPE_PREVIEW_ITEMS) {
            return preview + " 等共 " + topics.size() + " 项方向";
        }
        return preview + "（共 " + topics.size() + " 项）";
    }

    private String renderQuizGuidance(QuizPreparation preparation, StudyProfile quizProfile) {
        StringBuilder sb = new StringBuilder();
        sb.append("## 本次出题锁定参数\n\n");
        sb.append("- **生效学习画像**：").append(preparation.profileName())
                .append("（`").append(preparation.profileCode()).append("`）\n");
        sb.append("- **本次锁定方向**：**").append(preparation.selectedTopic()).append("**");
        if (preparation.userSpecified()) {
            if (preparation.hasWeightUpdate()) {
                sb.append("（用户指定方向，已同步更新出题范围权重 ")
                        .append(preparation.previousWeight()).append(" → ").append(preparation.currentWeight()).append("）\n");
            } else {
                sb.append("（用户指定方向）\n");
            }
        } else {
            sb.append("（服务端加权随机抽选，权重越小概率越大，范围来源 `").append(preparation.scopeSource().code())
                    .append("`，候选总数 ").append(preparation.candidateCount()).append(" 项");
            if (preparation.hasWeightUpdate()) {
                sb.append("，本次权重 ").append(preparation.previousWeight()).append(" → ").append(preparation.currentWeight());
            }
            sb.append("）\n");
        }

        if (!preparation.existingTitles().isEmpty()) {
            sb.append("\n### 知识库已有相关条目标题（去重参考，请避开完全重复的题）\n\n");
            for (String title : preparation.existingTitles()) {
                sb.append("- ").append(title).append("\n");
            }
        }

        sb.append("\n").append(templateLoader.quizRulesTemplate()).append("\n");
        String quizPhrasing = normalizeSetupText(quizProfile.quizPhrasingPreference());
        if (!quizPhrasing.isEmpty()) {
            sb.append("\n## 出题表述偏好（已配置）\n\n");
            sb.append("出题时请遵循以下表述偏好（仍须严格遵守绝不输出答案、解析或提示的红线）：\n\n");
            sb.append(quizPhrasing).append("\n");
        }
        String postQuizAction = normalizeSetupText(quizProfile.postQuizAction());
        if (!postQuizAction.isEmpty()) {
            sb.append("\n## 出题后动作（已配置）\n\n");
            sb.append("出题完成后请按以下动作执行（仍须严格遵守绝不输出答案、解析或提示的红线）：\n\n");
            sb.append(postQuizAction).append("\n");
        }
        sb.append("---\n");
        sb.append("**执行确认**：本次仅围绕「").append(preparation.selectedTopic())
                .append("」出一道具体、可作答的题；严格按固定格式输出题目，**绝不输出任何答案、解析或提示**。");
        if (!quizPhrasing.isEmpty()) {
            sb.append("题目表述请遵循上方「出题表述偏好」。");
        }
        if (!postQuizAction.isEmpty()) {
            sb.append("完成出题输出后，请按上方「出题后动作」执行。");
        }
        return sb.toString();
    }

    /** 规范化画像设置中的可选文本，未配置或仅空白时返回空字符串。 */
    private static String normalizeSetupText(String value) {
        return value == null ? "" : value.trim();
    }
}
