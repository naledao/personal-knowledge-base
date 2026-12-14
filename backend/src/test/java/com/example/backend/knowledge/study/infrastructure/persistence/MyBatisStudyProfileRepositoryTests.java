package com.example.backend.knowledge.study.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.infrastructure.config.ConfigStudyProfileRepository;
import com.example.backend.knowledge.study.infrastructure.config.StudyGuidanceProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 验证 MyBatis 学习画像仓储的 JSON 编解码、空表自动初始化与默认切换逻辑。 */
class MyBatisStudyProfileRepositoryTests {
    @Test
    void seedsFallbackProfileWhenDatabaseTableIsEmpty() {
        StudyProfileMapper mapper = mock(StudyProfileMapper.class);
        ConfigStudyProfileRepository fallback = new ConfigStudyProfileRepository(new StudyGuidanceProperties());
        StudyProfileRow seededRow = new StudyProfileRow();
        seededRow.setProfileCode("java-fullstack-interview");
        seededRow.setName("Java 全栈与 AI 工程面试");
        seededRow.setIsDefault(true);
        seededRow.setScopeSource("PROFILE");
        seededRow.setTopicsJson("[\"Redis\",\"MySQL\"]");
        when(mapper.findAll()).thenReturn(List.of(), List.of(seededRow));

        MyBatisStudyProfileRepository repo = new MyBatisStudyProfileRepository(mapper, fallback);
        List<StudyProfile> profiles = repo.findAll();

        verify(mapper).upsert(any(StudyProfileRow.class));
        assertThat(profiles).hasSize(1);
        assertThat(profiles.get(0).topics()).containsExactly("Redis", "MySQL");
    }

    @Test
    void clearsOtherDefaultAndSerializesTopicsOnSave() {
        StudyProfileMapper mapper = mock(StudyProfileMapper.class);
        ConfigStudyProfileRepository fallback = new ConfigStudyProfileRepository(new StudyGuidanceProperties());
        when(mapper.findAll()).thenReturn(List.of());

        MyBatisStudyProfileRepository repo = new MyBatisStudyProfileRepository(mapper, fallback);
        StudyProfile saved = repo.save(new StudyProfile(
                "general", "通用知识自测", true, QuizScopeSource.KB_CATEGORY,
                List.of("数据库", "网络"), "不限语言", "通俗图解"));

        verify(mapper).clearDefault();
        ArgumentCaptor<StudyProfileRow> captor = ArgumentCaptor.forClass(StudyProfileRow.class);
        verify(mapper).upsert(captor.capture());
        assertThat(captor.getValue().getTopicsJson()).contains("数据库", "网络");
        assertThat(saved.scopeSource()).isEqualTo(QuizScopeSource.KB_CATEGORY);
    }
}
