package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridIndexSyncService {
    private static final Logger log = LoggerFactory.getLogger(HybridIndexSyncService.class);
    private final HybridQuestionRepository repository;
    private final HybridSearchIndex index;
    private final HybridEmbedding embedding;
    public HybridIndexSyncService(HybridQuestionRepository repository, HybridSearchIndex index, HybridEmbedding embedding) {
        this.repository = repository;
        this.index = index;
        this.embedding = embedding;
    }
    public void synchronize() {
        index.initialize();
        List<HybridQuestion> questions = repository.findAllContent();
        Map<Long,String> existing = index.hashes();
        Set<Long> liveIds = new HashSet<>();
        boolean changed = false;
        for (HybridQuestion raw : questions) {
            liveIds.add(raw.id());
            try {
                HybridQuestion question = raw.plainText();
                String hash = embedding.contentHash(question);
                if (!hash.equals(existing.get(question.id()))) {
                    index.upsert(question, hash, embedding.document(question.embeddingText()));
                    changed = true;
                }
            } catch (RuntimeException ex) {
                // 单条失败不影响其余条目，下次整理重新比对哈希并补偿。
                log.warn("ES 同步条目 {} 失败", raw.id(), ex);
            }
        }
        for (long id : existing.keySet()) {
            if (!liveIds.contains(id)) {
                try { index.delete(id); changed = true; }
                catch (RuntimeException ex) { log.warn("ES 删除条目 {} 失败", id, ex); }
            }
        }
        // 仅在成功写入或删除后统一刷新一次。
        if (changed) index.refresh();
    }
}
