-- 为坚果云认证配置表增加加密密钥列，使数据库备份 SQL 可同时携带密文与密钥，导入后无需额外配置环境变量即可解密使用。
-- 安全说明：密钥与密文同库存放会降低静态加密防护强度，请仅在备份访问权限受控时使用。
ALTER TABLE jianguoyun_auth_config
    ADD COLUMN encryption_key TEXT NULL COMMENT '加密当前 app_password 所使用的原始密钥（随 SQL 导出以便导入即用）' AFTER app_password;
