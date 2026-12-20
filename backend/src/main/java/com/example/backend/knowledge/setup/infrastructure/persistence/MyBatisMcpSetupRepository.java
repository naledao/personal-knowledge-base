package com.example.backend.knowledge.setup.infrastructure.persistence;

import com.example.backend.knowledge.setup.domain.McpSetupException;
import com.example.backend.knowledge.setup.domain.McpSetupRepository;
import com.example.backend.knowledge.setup.domain.McpSetupState;
import org.springframework.stereotype.Repository;

/** 迁移未执行或状态行异常时失败关闭，不默认放行业务调用。 */
@Repository
public class MyBatisMcpSetupRepository implements McpSetupRepository {
    private final McpSetupMapper mapper;

    public MyBatisMcpSetupRepository(McpSetupMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public McpSetupState read() {
        return requireState(mapper.read());
    }

    @Override
    public McpSetupState lock() {
        return requireState(mapper.lock());
    }

    @Override
    public boolean saveDraft(long expectedRevision, String draftJson) {
        return mapper.saveDraft(expectedRevision, draftJson) == 1;
    }

    @Override
    public boolean complete(long expectedRevision, String requestId, String answerSkillCode,
            String answerMode, String answerPrompt, String organizePreference, String postQuizAction,
            String quizPhrasingPreference) {
        return mapper.complete(expectedRevision, requestId, answerSkillCode, answerMode, answerPrompt,
                organizePreference, postQuizAction, quizPhrasingPreference) == 1;
    }

    @Override
    public boolean updatePostQuizAction(long expectedRevision, String postQuizAction, String draftJson) {
        return mapper.updatePostQuizAction(expectedRevision, postQuizAction, draftJson) == 1;
    }

    @Override
    public boolean updateQuizPhrasingPreference(long expectedRevision, String quizPhrasingPreference, String draftJson) {
        return mapper.updateQuizPhrasingPreference(expectedRevision, quizPhrasingPreference, draftJson) == 1;
    }

    private static McpSetupState requireState(McpSetupState state) {
        if (state == null) {
            throw new McpSetupException("SETUP_UNAVAILABLE", "缺少设置状态记录，请先执行数据库迁移");
        }
        return state;
    }
}