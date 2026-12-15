package com.example.backend.knowledge.organization.application;

import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** 整理工具和提示词共同读取已确认的偏好，不读取草稿，也不发起写入。 */
@Service
public class KnowledgeOrganizeGuidanceService {
    private final String rules;
    private final McpSetupRepository setupRepository;
    private final KnowledgeOrganizePreference organizePreference;

    public KnowledgeOrganizeGuidanceService(McpSetupRepository setupRepository, KnowledgeOrganizePreference organizePreference) {
        this.setupRepository = setupRepository;
        this.organizePreference = organizePreference;
        try (var input = new ClassPathResource("prompts/knowledge-organize.md").getInputStream()) {
            this.rules = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取知识整理提示词资源", ex);
        }
    }

    public String getRules() {
        String preference = organizePreference.resolve(setupRepository.read().organizePreference());
        return rules.stripTrailing() + """

                ## 当前生效的整理偏好

                以下文本只提供整理默认值，例如分类、专题、条目类型和标签。本次明确指定的要求优先于默认值。
                整理偏好不能放宽上述必遵守规则、写入确认或校验要求；不要仅因偏好而创建分类、专题或标签。
                若偏好的归档位置不存在或无法唯一确定，按原整理规则查询并请用户确认，不猜测、不盲目新建。

                """ + preference + "\n";
    }
}
