package com.example.backend.knowledge.study.application;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 学习画像管理应用服务：负责画像详情查询、新建/更新、切换默认画像及删除。
 */
@Service
public class StudyProfileManagementService {
    private final StudyProfileRepository profileRepository;

    public StudyProfileManagementService(StudyProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    /** 面向前端设置页与 MCP 详情工具的完整画像视图。 */
    public record StudyProfileDetail(
            String profileCode,
            String name,
            boolean isDefault,
            String scopeSource,
            List<String> topics,
            String techStackRule,
            String explainStyleRule) {
    }

    /** 新建或更新学习画像的命令对象。 */
    public record SaveStudyProfileCommand(
            String profileCode,
            String name,
            Boolean isDefault,
            String scopeSource,
            List<String> topics,
            String techStackRule,
            String explainStyleRule) {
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
        if (profileCode == null || profileCode.isBlank()) {
            return toDetail(profileRepository.findDefault());
        }
        StudyProfile found = profileRepository.findByCode(profileCode)
                .orElseThrow(() -> new IllegalArgumentException("未找到学习画像: " + profileCode.trim()));
        return toDetail(found);
    }

    /** 新建或更新学习画像。 */
    @Transactional
    public StudyProfileDetail save(SaveStudyProfileCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("学习画像请求体不能为空");
        }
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
                command.explainStyleRule());
        return toDetail(profileRepository.save(profile));
    }

    /** 将指定画像设为默认激活画像。 */
    @Transactional
    public StudyProfileDetail setDefault(String profileCode) {
        return toDetail(profileRepository.setDefault(profileCode));
    }

    /** 删除指定学习画像（至少保留一个画像）。 */
    @Transactional
    public void delete(String profileCode) {
        profileRepository.deleteByCode(profileCode);
    }

    /** 返回日常编辑的画像快照及版本，局部更新时用该版本避免覆盖并发改动。 */
    public StudyProfileEditSnapshot getEditSnapshot(String profileCode) {
        StudyProfileDetail profile = getDetail(profileCode);
        return new StudyProfileEditSnapshot(profile, revision(profile));
    }

    public record StudyProfileEditSnapshot(StudyProfileDetail profile, String revision) { }

    /** 仅更新指定字段；null 保留，空文本或空数组表示明确清空。 */
    @Transactional
    public StudyProfileEditSnapshot patch(String profileCode, String expectedRevision, String name,
            String scopeSource, List<String> topics, String techStackRule, String explainStyleRule) {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("必须指定要修改的画像标识");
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
                explainStyleRule == null ? current.explainStyleRule() : explainStyleRule);
        if (next.scopeSource() == QuizScopeSource.PROFILE && next.topics().isEmpty()) {
            throw new IllegalArgumentException("使用自定义大纲出题时，需要至少一项大纲");
        }
        StudyProfileDetail saved = toDetail(profileRepository.save(next));
        return new StudyProfileEditSnapshot(saved, revision(saved));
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
                profile.explainStyleRule());
    }
}
