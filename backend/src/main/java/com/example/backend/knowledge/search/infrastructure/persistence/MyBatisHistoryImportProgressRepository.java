package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.model.HistoryImportProgress;
import com.example.backend.knowledge.search.domain.repository.HistoryImportProgressRepository;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;

@Repository
public class MyBatisHistoryImportProgressRepository implements HistoryImportProgressRepository {
    private final HistoryImportProgressMapper mapper;
    public MyBatisHistoryImportProgressRepository(HistoryImportProgressMapper mapper) { this.mapper = mapper; }

    @Override public HistoryImportProgress find() {
        var r = mapper.find();
        if (r == null) return null;
        var ids = r.failedIds() == null || r.failedIds().isBlank() ? List.<Long>of()
                : Arrays.stream(r.failedIds().split(",")).map(Long::valueOf).toList();
        return new HistoryImportProgress(true, r.jobId(), HistoryImportProgress.State.valueOf(r.state()),
                r.total(), r.processed(), r.succeeded(), r.failed(), ids, r.tasksAhead(), r.submittedAt(),
                r.startedAt(), r.finishedAt(), r.updatedAt(), r.errorMessage());
    }
    private HistoryImportProgressMapper.Row row(HistoryImportProgress p) {
        return new HistoryImportProgressMapper.Row(p.jobId(), p.state().name(), p.total(), p.processed(),
                p.succeeded(), p.failed(), p.tasksAheadAtSubmit(), p.failedIds().stream().map(String::valueOf)
                .collect(Collectors.joining(",")), p.message(), p.submittedAt(), p.startedAt(), p.finishedAt(), p.updatedAt());
    }
    @Override public void save(HistoryImportProgress p) { mapper.save(row(p)); }
    @Override public void updateActive(HistoryImportProgress p) { mapper.updateActive(row(p)); }
    @Override public void restore(String jobId, HistoryImportProgress previous) {
        if (previous == null) mapper.deleteQueued(jobId);
        else mapper.restore(jobId, row(previous));
    }
}
