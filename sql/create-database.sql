-- =============================================================================
-- 建库脚本（仅首次本地建库时执行一次；云数据库由平台建库，跳过本文件）
-- 用法：mysql -u root -p < create-database.sql
-- 之后：mysql -u root -p --default-character-set=utf8mb4 study_plan < schema.sql
--       mysql -u root -p --default-character-set=utf8mb4 study_plan < seed.sql
-- 不会删除已有的库：库已存在时本脚本什么也不做。
-- =============================================================================
CREATE DATABASE IF NOT EXISTS study_plan
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
