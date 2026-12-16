package com.example.backend.knowledge.question.infrastructure.backfill;

import com.example.backend.knowledge.question.application.QuestionPlainTextBackfillService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 应用就绪后触发知识条目纯文本检索列的幂等存量回填。
 * 可通过 knowledge.search.plain-text-backfill-enabled=false 关闭自动回填。
 */
@Component
@ConditionalOnProperty(name = "knowledge.search.plain-text-backfill-enabled", havingValue = "true", matchIfMissing = true)
public class QuestionPlainTextBackfillStartupRunner {
    private static final Logger log = LoggerFactory.getLogger(QuestionPlainTextBackfillStartupRunner.class);

    private final QuestionPlainTextBackfillService backfillService;

    public QuestionPlainTextBackfillStartupRunner(QuestionPlainTextBackfillService backfillService) {
        this.backfillService = backfillService;
    }

    /** 在 Spring Boot 应用启动就绪后执行幂等回填，异常仅记录告警而不影响服务可用性。 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            backfillService.backfillAll();
        } catch (RuntimeException ex) {
            log.warn("启动后回填知识条目纯文本检索列失败，将在下次启动时自动重试", ex);
        }
    }
}
