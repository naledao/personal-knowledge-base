package com.example.backend.knowledge.study.domain.repository;

import com.example.backend.knowledge.study.domain.model.StudyProfile;
import java.util.List;
import java.util.Optional;

/**
 * 学习画像仓储接口：一期由配置实现，二期由 MyBatis 持久化实现。
 */
public interface StudyProfileRepository {
    /** 数据库实现锁定画像，防止确认草稿时覆盖并发修改。 */
    default void lockForSetup() { }

    /** 查询全部可用学习画像。 */
    List<StudyProfile> findAll();

    /** 按画像标识精确查询（忽略大小写）。 */
    Optional<StudyProfile> findByCode(String profileCode);

    /** 获取默认激活的学习画像。 */
    StudyProfile findDefault();

    /** 保存或更新学习画像，若 isDefault 为 true 则同步取消其他画像的默认状态。 */
    StudyProfile save(StudyProfile profile);

    /** 将指定画像设为默认激活画像。 */
    StudyProfile setDefault(String profileCode);

    /** 按画像标识删除学习画像。 */
    void deleteByCode(String profileCode);
}
