package com.example.backend.knowledge.setup.application;

import com.example.backend.knowledge.organization.application.KnowledgeOrganizePreference;
import com.example.backend.knowledge.setup.domain.McpSetupException;
import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import com.example.backend.knowledge.setup.domain.McpSetupState;
import com.example.backend.knowledge.study.application.StudyAnswerMode;
import com.example.backend.knowledge.study.application.StudyAnswerSkills;
import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 对话设置只修改草稿，确认后才在同一事务里保存画像和完成状态。 */
@Service
public class McpSetupService {
    private static final int SCHEMA_VERSION = 1;
    private static final Set<String> SOURCES = Set.of("profile", "kb_category", "kb_topic");
    private static final ObjectMapper JSON = new ObjectMapper();
    private final McpSetupRepository repository;
    private final StudyProfileManagementService profiles;

    private final StudyAnswerSkills answerSkills;
    private final KnowledgeOrganizePreference organizePreference;

    public McpSetupService(McpSetupRepository repository, StudyProfileManagementService profiles,
            StudyAnswerSkills answerSkills, KnowledgeOrganizePreference organizePreference) {
        this.repository = repository;
        this.profiles = profiles;
        this.answerSkills = answerSkills;
        this.organizePreference = organizePreference;
    }

    public record Draft(long baseRevision, StudyProfileDetail defaultBaseline, StudyProfileDetail targetBaseline,
            StudyProfileDetail candidate, String answerSkillCode, String answerMode, String answerPrompt,
            String organizePreference, String postQuizAction, String quizPhrasingPreference) { }

    public record Field(String id, String title, String description, boolean required,
            List<String> allowedValues, Object currentValue, Object proposedValue, String state) { }

    public record ProfileOption(String profileCode, String name, boolean isDefault, String scopeSource, int topicCount) { }

    public record SetupView(String status, boolean setupCompleted, int schemaVersion, long revision, Long activeRevision,
            boolean hasDraft, List<Field> fields, List<String> missingFields,
            List<ProfileOption> availableProfiles, List<StudyAnswerSkills.Summary> availableAnswerSkills,
            List<StudyAnswerMode.Option> availableAnswerModes) { }

    public record FinishResult(String status, boolean setupCompleted, long activeRevision) { }

    /** 出题后动作配置视图，供前端配置页面读取与保存回显。 */
    public record PostQuizActionSettings(String postQuizAction, long revision) { }

    /** 出题表述偏好配置视图，供前端配置页面读取与保存回显。 */
    public record QuizPhrasingPreferenceSettings(String quizPhrasingPreference, long revision) { }

    /** 读取当前生效的出题后动作配置，不读取未提交的 MCP 设置草稿。 */
    public PostQuizActionSettings getPostQuizActionSettings() {
        McpSetupState state = checked(repository.read());
        return new PostQuizActionSettings(currentPostQuizAction(state), state.revision());
    }

    /** 直接更新生效的出题后动作配置（留空表示清除），并同步已有未提交草稿中的该字段，避免后续完成设置时被旧草稿覆盖。 */
    @Transactional
    public PostQuizActionSettings updatePostQuizAction(String postQuizAction) {
        McpSetupState state = checked(repository.lock());
        String normalized = postQuizAction == null ? "" : text(postQuizAction, "postQuizAction");
        validatePostQuizAction(normalized);
        String toStore = normalized.isEmpty() ? null : normalized;
        String updatedDraftJson = null;
        if (state.draftJson() != null) {
            // 若存在未提交的 MCP 设置草稿，同步更新其中的 postQuizAction，保持草稿与最新生效值一致。
            Draft draft = readDraft(state);
            Draft synced = new Draft(draft.baseRevision(), draft.defaultBaseline(), draft.targetBaseline(),
                    draft.candidate(), draft.answerSkillCode(), draft.answerMode(), draft.answerPrompt(),
                    draft.organizePreference(), normalized, selectedQuizPhrasingPreference(state, draft));
            updatedDraftJson = writeDraft(synced);
        }
        if (!repository.updatePostQuizAction(state.revision(), toStore, updatedDraftJson)) {
            throw conflict();
        }
        McpSetupState updated = checked(repository.read());
        return new PostQuizActionSettings(currentPostQuizAction(updated), updated.revision());
    }

    /** 读取当前生效的出题表述偏好配置，不读取未提交的 MCP 设置草稿。 */
    public QuizPhrasingPreferenceSettings getQuizPhrasingPreferenceSettings() {
        McpSetupState state = checked(repository.read());
        return new QuizPhrasingPreferenceSettings(currentQuizPhrasingPreference(state), state.revision());
    }

    /** 直接更新生效的出题表述偏好配置（留空表示清除），并同步已有未提交草稿中的该字段，避免后续完成设置时被旧草稿覆盖。 */
    @Transactional
    public QuizPhrasingPreferenceSettings updateQuizPhrasingPreference(String quizPhrasingPreference) {
        McpSetupState state = checked(repository.lock());
        String normalized = quizPhrasingPreference == null ? "" : text(quizPhrasingPreference, "quizPhrasingPreference");
        validateQuizPhrasingPreference(normalized);
        String toStore = normalized.isEmpty() ? null : normalized;
        String updatedDraftJson = null;
        if (state.draftJson() != null) {
            // 若存在未提交的 MCP 设置草稿，同步更新其中的 quizPhrasingPreference，保持草稿与最新生效值一致。
            Draft draft = readDraft(state);
            Draft synced = new Draft(draft.baseRevision(), draft.defaultBaseline(), draft.targetBaseline(),
                    draft.candidate(), draft.answerSkillCode(), draft.answerMode(), draft.answerPrompt(),
                    draft.organizePreference(), selectedPostQuizAction(state, draft), normalized);
            updatedDraftJson = writeDraft(synced);
        }
        if (!repository.updateQuizPhrasingPreference(state.revision(), toStore, updatedDraftJson)) {
            throw conflict();
        }
        McpSetupState updated = checked(repository.read());
        return new QuizPhrasingPreferenceSettings(currentQuizPhrasingPreference(updated), updated.revision());
    }

    /** 只读返回目录及建议值；查询目录不会创建或确认草稿。 */
    public SetupView status() {
        McpSetupState state = checked(repository.read());
        return view(state, readDraft(state), profiles.listDetails());
    }

    /** 对单项设置应用用户选定的操作，预填字段不要求逐项再次输入。 */
    @Transactional
    public SetupView saveStep(long expectedRevision, String field, String operation, String value, List<String> topics) {
        McpSetupState state = lock(expectedRevision);
        List<StudyProfileDetail> available = profiles.listDetails();
        StudyProfileDetail current = currentDefault(available);
        Draft draft = readDraft(state);
        if (draft == null) {
            draft = new Draft(baseRevision(state), current, current, current, answerSkills.effectiveCode(state.answerSkillCode()),
                    currentAnswerMode(state), currentAnswerPrompt(state), currentOrganizePreference(state),
                    currentPostQuizAction(state), currentQuizPhrasingPreference(state));
        }
        if (field == null || operation == null) {
            throw invalid("必须指定字段和操作");
        }
        String activeSkill = answerSkills.effectiveCode(state.answerSkillCode());
        String selectedSkill = draft.answerSkillCode() == null ? activeSkill : draft.answerSkillCode();
        String selectedMode = draft.answerMode() == null ? currentAnswerMode(state) : draft.answerMode();
        String selectedPrompt = draft.answerPrompt() == null ? currentAnswerPrompt(state) : draft.answerPrompt();
        String selectedOrganize = selectedOrganizePreference(state, draft);
        String selectedPostQuizAction = selectedPostQuizAction(state, draft);
        String selectedQuizPhrasing = selectedQuizPhrasingPreference(state, draft);
        for (Field setting : fields(current, draft.candidate(), activeSkill, selectedSkill, state, selectedMode,
                selectedPrompt, selectedOrganize, selectedPostQuizAction, selectedQuizPhrasing)) {
            if (setting.id().equals(field) && setting.required() && ("skip".equals(operation) || "clear".equals(operation))) {
                throw invalid(field + " 为必填项");
            }
        }
        StudyProfileDetail candidate = draft.candidate();
        StudyProfileDetail baseline = draft.targetBaseline();
        if ("quizPhrasingPreference".equals(field)) {
            selectedQuizPhrasing = switch (operation) {
                case "set" -> text(value, field);
                case "use_current" -> currentQuizPhrasingPreference(state);
                case "clear" -> "";
                case "skip" -> selectedQuizPhrasing;
                default -> throw invalid("未知出题表述偏好操作：" + operation);
            };
            validateQuizPhrasingPreference(selectedQuizPhrasing);
        } else if ("postQuizAction".equals(field)) {
            selectedPostQuizAction = switch (operation) {
                case "set" -> text(value, field);
                case "use_current" -> currentPostQuizAction(state);
                case "clear" -> "";
                case "skip" -> selectedPostQuizAction;
                default -> throw invalid("未知出题后动作操作：" + operation);
            };
            validatePostQuizAction(selectedPostQuizAction);
        } else if ("organizePreference".equals(field)) {
            selectedOrganize = switch (operation) {
                case "set" -> text(value, field);
                case "use_current" -> currentOrganizePreference(state);
                case "clear" -> "";
                case "skip" -> selectedOrganize;
                default -> throw invalid("未知整理偏好操作：" + operation);
            };
            validateOrganizePreference(selectedOrganize);
        } else if ("answerMode".equals(field)) {
            selectedMode = switch (operation) {
                case "set" -> required(value, field);
                case "use_current" -> currentAnswerMode(state);
                default -> throw invalid("主回答模式只能选择已列出的一项");
            };
            if (StudyAnswerMode.find(selectedMode) == null) {
                throw invalid("未知主回答模式：" + selectedMode);
            }
        } else if ("answerPrompt".equals(field)) {
            selectedPrompt = switch (operation) {
                case "set" -> text(value, field);
                case "use_current" -> currentAnswerPrompt(state);
                case "clear" -> "";
                case "skip" -> selectedPrompt;
                default -> throw invalid("未知提示词操作：" + operation);
            };
            if (selectedPrompt.length() > 4000) {
                throw invalid("自定义主回答提示词不能超过 4000 字符");
            }
        } else if ("answerSkill".equals(field)) {
            selectedSkill = switch (operation) {
                case "set" -> required(value, field);
                case "use_current" -> activeSkill;
                default -> throw invalid("默认解答 Skill 只能选择目录中的一项或沿用当前值");
            };
            if (!answerSkills.contains(selectedSkill)) {
                throw invalid("未知解答 Skill：" + selectedSkill);
            }
        } else if ("profileCode".equals(field)) {
            switch (operation) {
                case "use_current" -> {
                    candidate = current;
                    baseline = current;
                }
                case "set" -> {
                    String code = required(value, field);
                    baseline = find(available, code);
                    candidate = baseline == null
                            ? new StudyProfileDetail(code, "", true, "profile", List.of(), "", "")
                            : baseline;
                    // 新建时先校验标识，名称留到下一步再填写。
                    validate(candidate, true);
                }
                default -> throw invalid("默认学习画像只能选择已有画像、新标识或沿用当前默认画像");
            }
        } else {
            candidate = patch(candidate, baseline, field, operation, value, topics);
            validate(candidate, true);
        }
        Draft updated = new Draft(draft.baseRevision(), draft.defaultBaseline(), baseline, candidate, selectedSkill,
                selectedMode, selectedPrompt, selectedOrganize, selectedPostQuizAction, selectedQuizPhrasing);
        if (!repository.saveDraft(expectedRevision, writeDraft(updated))) {
            throw conflict();
        }
        return view(checked(repository.read()), updated, available);
    }

    /** 校验最新版本以及画像基线，出现并发修改时不覆盖别人的设置。 */
    @Transactional
    public FinishResult finish(long expectedRevision, String requestId) {
        String key = required(requestId, "requestId");
        if (key.length() > 80) {
            throw invalid("requestId 不能超过 80 个字符");
        }
        McpSetupState state = checked(repository.lock());
        if (Long.valueOf(expectedRevision).equals(state.committedDraftRevision())
                && key.equals(state.committedRequestId())) {
            return new FinishResult("COMPLETED", true, state.activeRevision());
        }
        checkRevision(state, expectedRevision);
        Draft draft = readDraft(state);
        if (draft == null) {
            if (state.completed()) {
                throw invalid("没有待确认的修改");
            }
            // 首次可确认完整的现有配置，但先保存一版草稿以绑定最终确认。
            throw invalid("请先保存一项设置，或沿用当前默认画像");
        }
        StudyProfileDetail candidate = draft.candidate();
        String selectedMode = draft.answerMode() == null ? currentAnswerMode(state) : draft.answerMode();
        String selectedPrompt = draft.answerPrompt() == null ? currentAnswerPrompt(state) : draft.answerPrompt();
        if (StudyAnswerMode.find(selectedMode) == null || selectedPrompt.length() > 4000) {
            throw invalid("待提交的主回答设置无效");
        }
        List<String> missing = missing(candidate, selectedMode, selectedPrompt);
        if (!missing.isEmpty()) {
            throw invalid("请补全字段：" + String.join(", ", missing));
        }
        String selectedSkill = draft.answerSkillCode() == null
                ? answerSkills.effectiveCode(state.answerSkillCode()) : draft.answerSkillCode();
        if (!answerSkills.contains(selectedSkill)) {
            throw invalid("待提交的解答 Skill 不再可用，请重新选择");
        }
        StudyProfile normalized = validate(candidate, false);
        profiles.lockProfilesForSetup();
        List<StudyProfileDetail> latest = profiles.listDetails();
        if (draft.baseRevision() != baseRevision(state)
                || !draft.defaultBaseline().equals(currentDefault(latest))
                || !java.util.Objects.equals(draft.targetBaseline(), find(latest, normalized.profileCode()))) {
            throw conflict();
        }
        StudyProfileDetail target = draft.targetBaseline();
        if (target == null || !sameSettings(target, normalized)) {
            profiles.save(new SaveStudyProfileCommand(normalized.profileCode(), normalized.name(), true,
                    normalized.scopeSource().code(), normalized.topics(), normalized.techStackRule(),
                    normalized.explainStyleRule()));
        } else if (!target.isDefault()) {
            profiles.setDefault(normalized.profileCode());
        }
        String selectedOrganize = selectedOrganizePreference(state, draft);
        validateOrganizePreference(selectedOrganize);
        String selectedPostQuizAction = selectedPostQuizAction(state, draft);
        validatePostQuizAction(selectedPostQuizAction);
        String storedPostQuizAction = selectedPostQuizAction.isEmpty() ? null : selectedPostQuizAction;
        String selectedQuizPhrasing = selectedQuizPhrasingPreference(state, draft);
        validateQuizPhrasingPreference(selectedQuizPhrasing);
        String storedQuizPhrasing = selectedQuizPhrasing.isEmpty() ? null : selectedQuizPhrasing;
        if (!repository.complete(expectedRevision, key, selectedSkill, selectedMode, selectedPrompt,
                selectedOrganize, storedPostQuizAction, storedQuizPhrasing)) {
            throw conflict();
        }
        return new FinishResult("COMPLETED", true, expectedRevision + 1);
    }

    /** 取消仅丢弃当前草稿，不影响之前确认的设置。 */
    @Transactional
    public SetupView cancel(long expectedRevision) {
        McpSetupState state = lock(expectedRevision);
        if (state.draftJson() != null && !repository.saveDraft(expectedRevision, null)) {
            throw conflict();
        }
        return view(checked(repository.read()), null, profiles.listDetails());
    }

    private McpSetupState lock(long revision) {
        McpSetupState state = checked(repository.lock());
        checkRevision(state, revision);
        return state;
    }

    private static McpSetupState checked(McpSetupState state) {
        if (state.schemaVersion() != SCHEMA_VERSION) {
            throw new McpSetupException("SETUP_UNAVAILABLE", "不支持当前设置数据版本");
        }
        return state;
    }

    private static void checkRevision(McpSetupState state, long expectedRevision) {
        if (state.revision() != expectedRevision) {
            throw conflict();
        }
    }

    private static long baseRevision(McpSetupState state) {
        return state.activeRevision() == null ? 0 : state.activeRevision();
    }

    private static StudyProfileDetail currentDefault(List<StudyProfileDetail> available) {
        return available.stream().filter(StudyProfileDetail::isDefault).findFirst()
                .orElseThrow(() -> new McpSetupException("SETUP_UNAVAILABLE", "无法读取默认学习画像"));
    }

    private static StudyProfileDetail find(List<StudyProfileDetail> available, String code) {
        return available.stream().filter(p -> p.profileCode().equalsIgnoreCase(code)).findFirst().orElse(null);
    }

    private SetupView view(McpSetupState state, Draft draft, List<StudyProfileDetail> available) {
        StudyProfileDetail current = currentDefault(available);
        StudyProfileDetail proposed = draft == null ? current : draft.candidate();
        String activeSkill = answerSkills.effectiveCode(state.answerSkillCode());
        String proposedSkill = draft == null || draft.answerSkillCode() == null ? activeSkill : draft.answerSkillCode();
        String proposedMode = draft == null || draft.answerMode() == null ? currentAnswerMode(state) : draft.answerMode();
        String proposedPrompt = draft == null || draft.answerPrompt() == null ? currentAnswerPrompt(state) : draft.answerPrompt();
        return new SetupView(state.status(), state.completed(), state.schemaVersion(), state.revision(), state.activeRevision(),
                draft != null, fields(current, proposed, activeSkill, proposedSkill, state, proposedMode, proposedPrompt,
                        selectedOrganizePreference(state, draft), selectedPostQuizAction(state, draft),
                        selectedQuizPhrasingPreference(state, draft)),
                missing(proposed, proposedMode, proposedPrompt), available.stream()
                        .map(profile -> new ProfileOption(profile.profileCode(), profile.name(), profile.isDefault(),
                                profile.scopeSource(), profile.topics().size()))
                        .toList(), answerSkills.list(), StudyAnswerMode.options());
    }

    private List<Field> fields(StudyProfileDetail current, StudyProfileDetail proposed,
            String activeSkill, String proposedSkill, McpSetupState state, String proposedMode, String proposedPrompt,
            String proposedOrganize, String proposedPostQuizAction, String proposedQuizPhrasing) {
        return List.of(
                field("profileCode", "默认学习画像", "选择已有画像、沿用默认画像或指定新标识", true, List.of(), current.profileCode(), proposed.profileCode()),
                field("name", "画像名称", "新建画像时需要提供显示名称", true, List.of(), current.name(), proposed.name()),
                field("scopeSource", "出题范围来源", "自定义大纲、知识库分类或专题", true, List.of("profile", "kb_category", "kb_topic"), current.scopeSource(), proposed.scopeSource()),
                field("topics", "自定义大纲", "按自定义大纲出题时至少需要一项；切换范围来源不会清空大纲", "profile".equals(proposed.scopeSource()), List.of(), current.topics(), proposed.topics()),
                field("techStackRule", "技术栈偏好", "可沿用、修改或清空", false, List.of(), current.techStackRule(), proposed.techStackRule()),
                field("explainStyleRule", "讲解风格", "可沿用、修改或清空；解答工具会读取生效画像", false, List.of(), current.explainStyleRule(), proposed.explainStyleRule()),
                field("answerMode", "主回答模式", "控制正文讲解方式，不改变辅助 Skill", true,
                        StudyAnswerMode.options().stream().map(StudyAnswerMode.Option::code).toList(),
                        currentAnswerMode(state), proposedMode),
                field("answerPrompt", "自定义主回答提示词", "仅在选择自定义主回答模式时生效", "custom".equals(proposedMode),
                        List.of(), currentAnswerPrompt(state), proposedPrompt),
                field("answerSkill", "辅助 Skill", "只补充主回答，可选关闭，不改变主回答模式", true,
                        answerSkills.list().stream().map(StudyAnswerSkills.Summary::code).toList(), activeSkill, proposedSkill),
                field("organizePreference", "知识库整理偏好", "可改整理范围、归档、条目类型、标签及正文偏好；清空自定义即恢复项目默认",
                        false, List.of(), organizePreference.resolve(currentOrganizePreference(state)),
                        organizePreference.resolve(proposedOrganize)),
                field("postQuizAction", "出题后动作", "告诉 AI 出题完成后要执行的后续动作；留空则无额外动作",
                        false, List.of(), currentPostQuizAction(state), proposedPostQuizAction),
                field("quizPhrasingPreference", "出题表述偏好", "控制 AI 出题时的语气、题干表达风格或表述习惯；留空则按默认出题规范执行",
                        false, List.of(), currentQuizPhrasingPreference(state), proposedQuizPhrasing));
    }

    private static Field field(String id, String title, String description, boolean required,
            List<String> allowed, Object current, Object proposed) {
        boolean empty = "".equals(proposed) || List.of().equals(proposed);
        String state = empty && required ? "MISSING" : java.util.Objects.equals(current, proposed) ? "UNCHANGED" : "CHANGED";
        return new Field(id, title, description, required, allowed, current, proposed, state);
    }

    private static String currentOrganizePreference(McpSetupState state) {
        return state.organizePreference() == null ? "" : state.organizePreference();
    }

    private static String selectedOrganizePreference(McpSetupState state, Draft draft) {
        return draft == null || draft.organizePreference() == null ? currentOrganizePreference(state) : draft.organizePreference();
    }

    private static void validateOrganizePreference(String preference) {
        if (preference.length() > 4000) {
            throw invalid("知识库整理偏好不能超过 4000 字符");
        }
    }

    /** 读取当前生效的出题后动作文本，未配置时返回空字符串。 */
    private static String currentPostQuizAction(McpSetupState state) {
        return state.postQuizAction() == null ? "" : state.postQuizAction();
    }

    /** 读取草稿中的出题后动作，兼容旧草稿缺少该字段的场景。 */
    private static String selectedPostQuizAction(McpSetupState state, Draft draft) {
        return draft == null || draft.postQuizAction() == null ? currentPostQuizAction(state) : draft.postQuizAction();
    }

    /** 校验出题后动作长度，防止过长文本污染出题提示词。 */
    private static void validatePostQuizAction(String postQuizAction) {
        if (postQuizAction.length() > 4000) {
            throw invalid("出题后动作不能超过 4000 字符");
        }
    }

    /** 读取当前生效的出题表述偏好文本，未配置时返回空字符串。 */
    private static String currentQuizPhrasingPreference(McpSetupState state) {
        return state.quizPhrasingPreference() == null ? "" : state.quizPhrasingPreference();
    }

    /** 读取草稿中的出题表述偏好，兼容旧草稿缺少该字段的场景。 */
    private static String selectedQuizPhrasingPreference(McpSetupState state, Draft draft) {
        return draft == null || draft.quizPhrasingPreference() == null
                ? currentQuizPhrasingPreference(state) : draft.quizPhrasingPreference();
    }

    /** 校验出题表述偏好长度，防止过长文本污染出题提示词。 */
    private static void validateQuizPhrasingPreference(String preference) {
        if (preference.length() > 4000) {
            throw invalid("出题表述偏好不能超过 4000 字符");
        }
    }

    private static String currentAnswerMode(McpSetupState state) {
        return StudyAnswerMode.effective(state.answerMode(), state.answerPrompt()).code();
    }

    private static String currentAnswerPrompt(McpSetupState state) {
        return state.answerPrompt() == null ? "" : state.answerPrompt();
    }

    private static List<String> missing(StudyProfileDetail proposed, String answerMode, String answerPrompt) {
        List<String> result = new ArrayList<>();
        if (proposed.name().isBlank()) {
            result.add("name");
        }
        if ("profile".equals(proposed.scopeSource()) && proposed.topics().isEmpty()) {
            result.add("topics");
        }
        if ("custom".equals(answerMode) && answerPrompt.isBlank()) {
            result.add("answerPrompt");
        }
        return List.copyOf(result);
    }

    private static StudyProfileDetail patch(StudyProfileDetail c, StudyProfileDetail baseline,
            String field, String operation, String value, List<String> topics) {
        if (!Set.of("name", "scopeSource", "topics", "techStackRule", "explainStyleRule").contains(field)) {
            throw invalid("未知设置字段：" + field);
        }
        if ("skip".equals(operation)) {
            return c;
        }
        if (!Set.of("set", "clear", "use_current").contains(operation)) {
            throw invalid("未知字段操作：" + operation);
        }
        boolean useCurrent = "use_current".equals(operation);
        String input = "clear".equals(operation) ? "" : value;
        String name = c.name();
        String source = c.scopeSource();
        List<String> outline = c.topics();
        String tech = c.techStackRule();
        String style = c.explainStyleRule();
        switch (field) {
            case "name" -> name = required(useCurrent && baseline != null ? baseline.name() : input, field);
            case "scopeSource" -> {
                source = useCurrent ? (baseline == null ? "profile" : baseline.scopeSource()) : required(input, field);
                if (!SOURCES.contains(source)) {
                    throw invalid("scopeSource 必须是 profile、kb_category 或 kb_topic");
                }
            }
            case "topics" -> {
                if ("set".equals(operation) && topics == null) {
                    throw invalid("请提供 topics 数组");
                }
                outline = useCurrent ? (baseline == null ? List.of() : baseline.topics())
                        : "clear".equals(operation) ? List.of() : topics.stream()
                                .filter(s -> s != null && !s.isBlank()).map(String::trim).distinct().toList();
            }
            case "techStackRule" -> tech = useCurrent ? (baseline == null ? "" : baseline.techStackRule()) : text(input, field);
            case "explainStyleRule" -> style = useCurrent ? (baseline == null ? "" : baseline.explainStyleRule()) : text(input, field);
            default -> throw invalid("未知设置字段：" + field);
        }
        if (outline.size() > 500 || outline.stream().anyMatch(item -> item.length() > 500)) {
            throw invalid("大纲最多 500 条，每条最多 500 字符");
        }
        return new StudyProfileDetail(c.profileCode(), name, true, source, outline, tech, style);
    }

    private static StudyProfile validate(StudyProfileDetail detail, boolean partial) {
        try {
            return new StudyProfile(detail.profileCode(), partial && detail.name().isBlank() ? "_" : detail.name(),
                    true, QuizScopeSource.fromValue(detail.scopeSource()), detail.topics(),
                    detail.techStackRule(), detail.explainStyleRule());
        } catch (IllegalArgumentException ex) {
            throw invalid(ex.getMessage());
        }
    }

    private static boolean sameSettings(StudyProfileDetail current, StudyProfile candidate) {
        return current.name().equals(candidate.name()) && current.scopeSource().equals(candidate.scopeSource().code())
                && current.topics().equals(candidate.topics()) && current.techStackRule().equals(candidate.techStackRule())
                && current.explainStyleRule().equals(candidate.explainStyleRule());
    }

    private static String required(String value, String field) {
        String output = text(value, field);
        if (output.isBlank()) {
            throw invalid(field + " 不能为空");
        }
        return output;
    }

    private static String text(String value, String field) {
        if (value == null || value.length() > 16000) {
            throw invalid(field + " 需要文本且最多 16000 字符");
        }
        return value.trim();
    }

    private static Draft readDraft(McpSetupState state) {
        if (state.draftJson() == null) {
            return null;
        }
        try {
            return JSON.readValue(state.draftJson(), Draft.class);
        } catch (JsonProcessingException ex) {
            throw new McpSetupException("SETUP_UNAVAILABLE", "设置草稿无法读取");
        }
    }

    private static String writeDraft(Draft draft) {
        try {
            return JSON.writeValueAsString(draft);
        } catch (JsonProcessingException ex) {
            throw new McpSetupException("SETUP_UNAVAILABLE", "设置草稿无法保存");
        }
    }

    private static McpSetupException conflict() {
        return new McpSetupException("SETUP_CONFLICT", "设置或画像已变化，请刷新并核对后重试；如画像基线已变化，请取消旧草稿后重开");
    }

    private static McpSetupException invalid(String message) {
        return new McpSetupException("SETUP_INVALID", message);
    }
}
