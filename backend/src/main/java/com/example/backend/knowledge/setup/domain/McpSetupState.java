package com.example.backend.knowledge.setup.domain;

/** 生效版本和草稿互相独立；实例从未确认过配置时才禁止业务调用。 */
public record McpSetupState(long revision, int schemaVersion, Long activeRevision, String draftJson,
        Long committedDraftRevision, String committedRequestId, String answerSkillCode, String answerMode, String answerPrompt,
        String organizePreference, String postQuizAction, String quizPhrasingPreference) {

    public boolean completed() {
        return activeRevision != null;
    }

    public String status() {
        return completed() ? "COMPLETED" : draftJson == null ? "NOT_STARTED" : "IN_PROGRESS";
    }
}