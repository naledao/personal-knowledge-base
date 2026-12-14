package com.example.backend.knowledge.study.infrastructure.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 学习与出题画像配置属性：绑定 application.yaml 中 app.study 配置段。
 */
@Component
@ConfigurationProperties(prefix = "app.study")
public class StudyGuidanceProperties {
    /** 配置的学习画像列表，至少应包含一个默认画像。 */
    private List<ProfileConfig> profiles = new ArrayList<>();

    public List<ProfileConfig> getProfiles() {
        return profiles;
    }

    public void setProfiles(List<ProfileConfig> profiles) {
        this.profiles = profiles == null ? new ArrayList<>() : profiles;
    }

    /** 单个学习画像的配置项。 */
    public static class ProfileConfig {
        private String profileCode;
        private String name;
        private boolean defaultProfile;
        private String scopeSource = "profile";
        private List<String> topics = new ArrayList<>();
        private String techStackRule;
        private String explainStyleRule;

        public String getProfileCode() {
            return profileCode;
        }

        public void setProfileCode(String profileCode) {
            this.profileCode = profileCode;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public boolean isDefaultProfile() {
            return defaultProfile;
        }

        public void setDefaultProfile(boolean defaultProfile) {
            this.defaultProfile = defaultProfile;
        }

        public String getScopeSource() {
            return scopeSource;
        }

        public void setScopeSource(String scopeSource) {
            this.scopeSource = scopeSource;
        }

        public List<String> getTopics() {
            return topics;
        }

        public void setTopics(List<String> topics) {
            this.topics = topics == null ? new ArrayList<>() : topics;
        }

        public String getTechStackRule() {
            return techStackRule;
        }

        public void setTechStackRule(String techStackRule) {
            this.techStackRule = techStackRule;
        }

        public String getExplainStyleRule() {
            return explainStyleRule;
        }

        public void setExplainStyleRule(String explainStyleRule) {
            this.explainStyleRule = explainStyleRule;
        }
    }
}
