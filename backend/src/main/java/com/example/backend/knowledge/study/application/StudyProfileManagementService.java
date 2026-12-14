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
