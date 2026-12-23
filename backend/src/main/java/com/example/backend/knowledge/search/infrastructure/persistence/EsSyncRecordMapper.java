package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Pending;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EsSyncRecordMapper {
    @Insert("<script>INSERT INTO es_sync_record(question_id, operation) VALUES <foreach collection='operations' index='questionId' item='operation' separator=','>(#{questionId}, #{operation})</foreach></script>")
    void insert(@Param("operations") Map<Long, Operation> operations);

    @Select("SELECT id, question_id FROM es_sync_record WHERE status = 'PENDING' ORDER BY id")
    @ConstructorArgs({@Arg(column="id", javaType=long.class), @Arg(column="question_id", javaType=long.class)})
    List<Pending> findPending();

    @Update("UPDATE es_sync_record SET status = 'COMPLETED', error_message = NULL WHERE question_id = #{questionId} AND id <= #{maxRecordId} AND status = 'PENDING'")
    void complete(@Param("questionId") long questionId, @Param("maxRecordId") long maxRecordId);

    @Update("UPDATE es_sync_record SET error_message = #{error} WHERE question_id = #{questionId} AND id <= #{maxRecordId} AND status = 'PENDING'")
    void fail(@Param("questionId") long questionId, @Param("maxRecordId") long maxRecordId, @Param("error") String error);
}