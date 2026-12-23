package com.example.backend.knowledge.study.infrastructure.persistence;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import com.example.backend.knowledge.study.infrastructure.config.ConfigStudyProfileRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 基于 MySQL + MyBatis 的学习画像仓储实现（二期主仓储），空表时自动同步配置文件种子。
 */
@Repository
@Primary
public class MyBatisStudyProfileRepository implements StudyProfileRepository {
    @Override
    public void lockForSetup() {
        mapper.lockForSetup();
    }

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() { };

    private final StudyProfileMapper mapper;
    private final ConfigStudyProfileRepository fallbackRepository;

    public MyBatisStudyProfileRepository(
            StudyProfileMapper mapper,
            ConfigStudyProfileRepository fallbackRepository) {
        this.mapper = mapper;
        this.fallbackRepository = fallbackRepository;
    }

    @Override
    @Transactional
    public List<StudyProfile> findAll() {
        return loadAllRowsEnsuringSeed().stream().map(this::toDomain).toList();
    }

    @Override
    @Transactional
    public Optional<StudyProfile> findByCode(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return Optional.empty();
        }
        String trimmed = profileCode.trim();
        StudyProfileRow row = mapper.findByCode(trimmed);
        if (row == null && mapper.findAll().isEmpty()) {
            seedFromFallback();
            row = mapper.findByCode(trimmed);
        }
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(toDomain(row));
    }

    @Override
    @Transactional
    public StudyProfile findDefault() {
        List<StudyProfile> all = findAll();
        return all.stream()
                .filter(StudyProfile::isDefault)
                .findFirst()
                .orElse(all.get(0));
    }

    @Override
    @Transactional
    public StudyProfile save(StudyProfile profile) {
        List<StudyProfileRow> existingRows = loadAllRowsEnsuringSeed();
        boolean effectiveDefault = profile.isDefault();
        if (effectiveDefault) {
            mapper.clearDefault();
        } else if (existingRows.isEmpty()) {
            effectiveDefault = true;
        } else {
            boolean otherDefaultExists = existingRows.stream()
                    .anyMatch(r -> !r.getProfileCode().equalsIgnoreCase(profile.profileCode())
                            && Boolean.TRUE.equals(r.getIsDefault()));
            if (!otherDefaultExists) {
                effectiveDefault = true;
            }
        }
        StudyProfile normalized = profile.withDefault(effectiveDefault);
        mapper.upsert(toRow(normalized));
        return findByCode(normalized.profileCode()).orElse(normalized);
    }

    @Override
    @Transactional
    public StudyProfile setDefault(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能为空");
        }
        StudyProfile existing = findByCode(profileCode)
                .orElseThrow(() -> new IllegalArgumentException("未找到学习画像: " + profileCode.trim()));
        mapper.clearDefault();
        mapper.markDefault(existing.profileCode());
        return existing.withDefault(true);
    }

    @Override
    @Transactional
    public void deleteByCode(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能为空");
        }
        List<StudyProfile> all = findAll();
        StudyProfile target = all.stream()
                .filter(p -> p.profileCode().equalsIgnoreCase(profileCode.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未找到学习画像: " + profileCode.trim()));
        if (all.size() <= 1) {
            throw new IllegalStateException("至少需要保留一个学习画像，无法删除最后一个画像");
        }
        mapper.deleteByCode(target.profileCode());
        if (target.isDefault()) {
            mapper.findAll().stream().findFirst()
                    .ifPresent(next -> mapper.markDefault(next.getProfileCode()));
        }
    }

    /** 确保空表时先从配置文件同步兜底画像种子，再返回当前全部行。 */
    private List<StudyProfileRow> loadAllRowsEnsuringSeed() {
        List<StudyProfileRow> rows = mapper.findAll();
        if (rows.isEmpty()) {
            seedFromFallback();
            rows = mapper.findAll();
        }
        return rows;
    }

    private void seedFromFallback() {
        for (StudyProfile profile : fallbackRepository.findAll()) {
            mapper.upsert(toRow(profile));
        }
    }

    private StudyProfile toDomain(StudyProfileRow row) {
        return new StudyProfile(
                row.getProfileCode(),
                row.getName(),
                Boolean.TRUE.equals(row.getIsDefault()),
                QuizScopeSource.fromValue(row.getScopeSource()),
                deserializeTopics(row.getTopicsJson()),
                row.getTechStackRule(),
                row.getExplainStyleRule(),
                row.getQuizPhrasingPreference(),
                row.getPostQuizAction());
    }

    private StudyProfileRow toRow(StudyProfile profile) {
        StudyProfileRow row = new StudyProfileRow();
        row.setProfileCode(profile.profileCode());
        row.setName(profile.name());
        row.setIsDefault(profile.isDefault());
        row.setScopeSource(profile.scopeSource().name());
        row.setTopicsJson(serializeTopics(profile.topics()));
        row.setTechStackRule(profile.techStackRule());
        row.setExplainStyleRule(profile.explainStyleRule());
        row.setQuizPhrasingPreference(profile.quizPhrasingPreference());
        row.setPostQuizAction(profile.postQuizAction());
        return row;
    }

    private List<String> deserializeTopics(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return OBJECT_MAPPER.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("解析学习画像大纲 JSON 失败", ex);
        }
    }

    private String serializeTopics(List<String> topics) {
        try {
            return OBJECT_MAPPER.writeValueAsString(topics == null ? List.of() : topics);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化学习画像大纲 JSON 失败", ex);
        }
    }
}
