package com.example.backend.jianguoyun.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 坚果云账号配置 MyBatis Mapper。 */
@Mapper
public interface JianguoyunAccountConfigMapper {
    @Select("SELECT id, config_key AS configKey, server_url AS serverUrl, username, app_password AS appPassword, "
            + "encryption_key AS encryptionKey, base_path AS basePath, last_verified_at AS lastVerifiedAt, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM jianguoyun_auth_config WHERE config_key = #{configKey}")
    JianguoyunAccountConfigRow findByConfigKey(@Param("configKey") String configKey);

    /** 仅查询记录已保存的加密密钥，避免在保存前冗余读取旧密文。 */
    @Select("SELECT encryption_key FROM jianguoyun_auth_config WHERE config_key = #{configKey}")
    String findEncryptionKeyByConfigKey(@Param("configKey") String configKey);

    /** 查询密码为密文但尚未回填加密密钥列的存量记录（供启动时幂等回填）。 */
    @Select("SELECT id, config_key AS configKey, server_url AS serverUrl, username, app_password AS appPassword, "
            + "encryption_key AS encryptionKey, base_path AS basePath, last_verified_at AS lastVerifiedAt, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM jianguoyun_auth_config "
            + "WHERE app_password LIKE 'enc:v1:%' AND (encryption_key IS NULL OR TRIM(encryption_key) = '')")
    List<JianguoyunAccountConfigRow> findEncryptedRowsMissingKey();

    @Insert("INSERT INTO jianguoyun_auth_config "
            + "(config_key, server_url, username, app_password, encryption_key, base_path, last_verified_at, created_at, updated_at) "
            + "VALUES (#{configKey}, #{serverUrl}, #{username}, #{appPassword}, #{encryptionKey}, #{basePath}, #{lastVerifiedAt}, #{createdAt}, #{updatedAt}) "
            + "ON DUPLICATE KEY UPDATE "
            + "server_url = VALUES(server_url), "
            + "username = VALUES(username), "
            + "app_password = VALUES(app_password), "
            + "encryption_key = VALUES(encryption_key), "
            + "base_path = VALUES(base_path), "
            + "last_verified_at = VALUES(last_verified_at), "
            + "updated_at = VALUES(updated_at)")
    int upsert(JianguoyunAccountConfigRow row);

    /** 仅在密文未变且密钥列仍为空时补写加密密钥，防止覆盖并发更新的新配置。 */
    @Update("UPDATE jianguoyun_auth_config SET encryption_key = #{encryptionKey} "
            + "WHERE id = #{id} AND app_password = #{expectedAppPassword} "
            + "AND (encryption_key IS NULL OR TRIM(encryption_key) = '')")
    int backfillEncryptionKey(
            @Param("id") Long id,
            @Param("expectedAppPassword") String expectedAppPassword,
            @Param("encryptionKey") String encryptionKey
    );

    @Delete("DELETE FROM jianguoyun_auth_config WHERE config_key = #{configKey}")
    int deleteByConfigKey(@Param("configKey") String configKey);
}
