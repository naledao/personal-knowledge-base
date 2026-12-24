package com.example.backend.knowledge.search.infrastructure.persistence;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
public interface HistoryImportProgressMapper {
    record Row(String jobId, String state, Integer total, int processed, int succeeded, int failed,
            int tasksAhead, String failedIds, String errorMessage, LocalDateTime submittedAt,
            LocalDateTime startedAt, LocalDateTime finishedAt, LocalDateTime updatedAt) {}

    String VALUES = "#{jobId},#{state},#{total},#{processed},#{succeeded},#{failed},#{tasksAhead},#{failedIds},#{errorMessage},#{submittedAt},#{startedAt},#{finishedAt},#{updatedAt}";
    String SET = "job_id=#{jobId},state=#{state},total=#{total},processed=#{processed},succeeded=#{succeeded},failed=#{failed},tasks_ahead=#{tasksAhead},failed_ids=#{failedIds},error_message=#{errorMessage},submitted_at=#{submittedAt},started_at=#{startedAt},finished_at=#{finishedAt},updated_at=#{updatedAt}";

    @Select("SELECT job_id AS jobId,state,total,processed,succeeded,failed,tasks_ahead AS tasksAhead,failed_ids AS failedIds,error_message AS errorMessage,submitted_at AS submittedAt,started_at AS startedAt,finished_at AS finishedAt,updated_at AS updatedAt FROM es_history_import_progress WHERE id=1")
    Row find();

    @Insert("INSERT INTO es_history_import_progress(id,job_id,state,total,processed,succeeded,failed,tasks_ahead,failed_ids,error_message,submitted_at,started_at,finished_at,updated_at) VALUES(1," + VALUES + ") ON DUPLICATE KEY UPDATE " + SET)
    void save(Row row);

    @Update("UPDATE es_history_import_progress SET " + SET + " WHERE id=1 AND job_id=#{jobId} AND state IN ('QUEUED','RUNNING')")
    void updateActive(Row row);

    @Delete("DELETE FROM es_history_import_progress WHERE id=1 AND job_id=#{jobId} AND state='QUEUED'")
    void deleteQueued(String jobId);

    @Update("UPDATE es_history_import_progress SET job_id=#{row.jobId},state=#{row.state},total=#{row.total},processed=#{row.processed},succeeded=#{row.succeeded},failed=#{row.failed},tasks_ahead=#{row.tasksAhead},failed_ids=#{row.failedIds},error_message=#{row.errorMessage},submitted_at=#{row.submittedAt},started_at=#{row.startedAt},finished_at=#{row.finishedAt},updated_at=#{row.updatedAt} WHERE id=1 AND job_id=#{jobId} AND state='QUEUED'")
    void restore(@Param("jobId") String jobId, @Param("row") Row row);
}
