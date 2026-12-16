package com.example.backend.knowledge.question.application;

import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 知识条目纯文本检索列存量回填应用服务：
 * 按主键游标分批扫描 question_plain_text 为空的历史记录并幂等回填，避免阻塞发版且兼容老数据。
 */
@Service
public class QuestionPlainTextBackfillService {
    private static final Logger log = LoggerFactory.getLogger(QuestionPlainTextBackfillService.class);
    static final int DEFAULT_BATCH_SIZE = 100;

    private final KnowledgeQuestionRepository repository;

    public QuestionPlainTextBackfillService(KnowledgeQuestionRepository repository) {
        this.repository = repository;
    }

    /** 使用默认批次大小执行全量幂等回填，返回实际更新的记录数。 */
    public int backfillAll() {
        return backfillAll(DEFAULT_BATCH_SIZE);
    }

    /** 按指定批次大小游标分批回填存量条目的纯文本检索列，返回实际更新的记录数。 */
    public int backfillAll(int batchSize) {
        if (batchSize <= 0) throw new IllegalArgumentException("回填批次大小必须大于 0");
        long afterId = 0L;
        int updated = 0;
        while (true) {
            List<KnowledgeQuestion> batch = repository.findUnindexedPlainTextBatch(afterId, batchSize);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            long lastId = afterId;
            for (KnowledgeQuestion item : batch) {
                if (item.id() == null || item.id() <= lastId) {
                    continue;
                }
                lastId = item.id();
                try {
                    updated += repository.updatePlainTextIfAbsent(
                            item.id(),
                            item.extractQuestionPlainText(),
                            item.extractSummaryPlainText(),
                            item.extractAnswerPlainText());
                } catch (RuntimeException ex) {
                    log.warn("回填知识条目纯文本检索列失败，条目ID={}", item.id(), ex);
                }
            }
            if (lastId <= afterId) {
                break;
            }
            afterId = lastId;
            if (batch.size() < batchSize) {
                break;
            }
        }
        if (updated > 0) {
            log.info("知识条目纯文本检索列存量回填完成，共更新 {} 条记录", updated);
        }
        return updated;
    }
}
