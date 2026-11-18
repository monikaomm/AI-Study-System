-- =============================================================================
-- 初始数据（种子数据）
-- 执行顺序：create-database.sql（仅首次）→ schema.sql → catalog.sql（科目 / 知识点 / 公共题库）→ 本文件
-- 执行方式：mysql -u root -p --default-character-set=utf8mb4 study_plan < seed.sql
-- 覆盖范围：三端都能立刻登录并看到数据 —— 学生有错题/方案/打卡/答疑，
--           教师有班级/题库/作业/学情，家长有绑定/周报/提醒
--
-- 修订（2026-10-16）：
--   1) 按外键依赖顺序重排（原版先插 teacher_subject / answer_record，被引用行尚不存在，
--      在外键检查开启时会报 1452 中断）。本文件全程开启外键检查，每条引用都会被校验。
--   2) 移除 USE 语句，由客户端指定目标库（适配云数据库）。
--   3) 题库由 8 题扩充到 30 题（数学 21 / 语文 4 / 英语 5），满足"做题 1~50 题"的冲刺演示。
--   4) 多选题答案约定：正确选项字母按字母序连写，如 "AC"。
--
-- 修订（2026-10-17）：
--   题库补一道 SUBJECTIVE 演示题（id 101）并入演示作业 paper#1，用于演示"教师人工批阅"。
--   依据：主观题不做自动判分，学生提交后只记 grade_status=1（待批阅），由教师写分。
--   连带变更：题库 30 → 31 题（数学 22 / 语文 4 / 英语 5）；paper#1 总分 40 → 50；
--             新增一条待批阅作答（is_correct / score 为 NULL，不计入得分）。
--
-- 修订（2026-10-18）：
--   科目、知识点、公共题库（30 题）拆到 catalog.sql，正式部署不导入本文件也有题可做；本文件只留演示数据。
--   连带变更：本文件引用的科目 / 知识点 / 题目 id 不变，须先执行 catalog.sql。
-- =============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 1;

-- ---------------- 1. 演示账号（密码统一 Test1234） ----------------
-- 哈希由 jBCrypt 生成：BCrypt.checkpw("Test1234", hash) = true（后端登录接口会再次验证）
INSERT INTO `user` (`id`, `phone`, `password_hash`, `role`, `nickname`, `status`, `token_version`) VALUES
  (1, '13800000001', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'STUDENT', '演示学生', 1, 1),
  (2, '13900000002', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'TEACHER', '演示教师', 1, 1),
  (3, '13700000003', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'PARENT',  '演示家长', 1, 1),
  -- 管理员（UC-C-08 / UC-A-01~06 后台管理）四端演示账号之一，密码同样 Test1234
  (4, '13600000004', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'ADMIN',   '演示管理员', 1, 1);

INSERT INTO `student_profile`
  (`user_id`, `real_name`, `student_no`, `grade`, `school`, `gender`, `parent_hint`) VALUES
  (1, '演示学生', 'S2026001', '八年级', '演示中学', 1, '八年级三班的演示学生');

-- 教师任教信息（UC-T-01）
INSERT INTO `teacher_subject` (`teacher_id`, `subject_id`, `school`, `cert_status`) VALUES
  (2, 1, '演示中学', 2);

-- 家长已绑定学生（BOUND）
INSERT INTO `family_binding`
  (`parent_id`, `student_id`, `relation`, `relation_remark`, `status`, `bound_at`, `visibility_scope`) VALUES
  (3, 1, '母亲', '演示学生的妈妈', 'BOUND', NOW(), '{"wrong":true,"report":true,"plan":true,"qa":false}');

-- 学情可见范围设置（UC-C-07）：答疑记录暂不开放给家长
INSERT INTO `user_visibility` (`student_id`, `parent_id`, `scope_json`) VALUES
  (1, NULL, '{"wrong":true,"report":true,"plan":true,"qa":false}');

-- ---------------- 2. 演示班级 ----------------
INSERT INTO `clazz` (`id`, `name`, `grade`, `teacher_id`, `subject_id`, `invite_code`, `member_count`) VALUES
  (1, '八年级 3 班', '八年级', 2, 1, 'AB12CD', 1);

INSERT INTO `class_member` (`clazz_id`, `student_id`, `join_status`, `wrong_count`, `active_at`) VALUES
  (1, 1, 1, 3, NOW());

-- ---------------- 3. 班级题库（教师自建 1 题，id 8；公共题库、科目、知识点在 catalog.sql） ----------------
INSERT INTO `question`
  (`id`, `subject_id`, `kp_id`, `chapter`, `type`, `difficulty`, `stem`, `options`, `answer`, `analysis`, `source`, `creator_id`, `clazz_id`) VALUES
  (8, 1, 8, '一次函数', 'CHOICE', 3, '已知一次函数过点 (1, 1) 与 (2, 3)，其斜率为？',
      '["A. 1","B. 2","C. 3","D. 0.5"]', 'B', '斜率 k = (3-1)/(2-1) = 2。', 'CLASS', 2, 1);

-- 题目-知识点关联
INSERT INTO `question_kp` (`question_id`, `kp_id`, `is_primary`) VALUES
  (8, 8, 1);

-- 题目审核记录（教师自建的第 8 题已提交，待管理员审核）
INSERT INTO `question_audit` (`question_id`, `submitter_id`, `auditor_id`, `status`, `opinion`, `submit_at`, `audit_at`) VALUES
  (8, 2, NULL, 'PENDING', NULL, NOW(), NULL);
-- ---------------- 4. 文件记录（错题原图，演示越权防护与 OCR 重试） ----------------
INSERT INTO `file_record`
  (`id`, `owner_id`, `biz_type`, `url`, `orig_name`, `mime_type`, `size_bytes`, `batch_id`, `retry_count`) VALUES
  (1, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-01.jpg', 'IMG_0001.jpg', 'image/jpeg', 56188, 'b20260921-01', 0),
  (2, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-02.jpg', 'IMG_0002.jpg', 'image/jpeg', 59777, 'b20260921-01', 1);

-- ---------------- 5. 演示作业（教师已发布，已分层） ----------------
INSERT INTO `paper`
  (`id`, `type`, `title`, `creator_id`, `clazz_id`, `layer`, `total_score`, `deadline`, `status`, `publish_at`, `submit_count`, `student_total`) VALUES
  (1, 'HOMEWORK', '一元二次方程 · 基础巩固', 2, 1, 'BASIC', 50, DATE_ADD(NOW(), INTERVAL 7 DAY), 1, NOW(), 1, 1);

INSERT INTO `paper_question` (`paper_id`, `question_id`, `seq`, `score`) VALUES
  (1, 1, 1, 10), (1, 2, 2, 10), (1, 3, 3, 10), (1, 6, 4, 10), (1, 101, 5, 10);

INSERT INTO `paper_student` (`paper_id`, `student_id`, `layer`, `assign_type`, `submit_status`, `submit_at`, `score`) VALUES
  (1, 1, 'BASIC', 'MANUAL', 1, NOW(), 20);

-- ---------------- 6. 作答记录（paper_question 共 5 题，5 条全部作答：4 条已判分 2 对 2 错共 20 分 + 1 条主观题待批阅） ----------------
INSERT INTO `answer_record`
  (`student_id`, `paper_id`, `question_id`, `answer`, `is_uncertain`, `is_correct`, `score`, `grade_status`, `cost_ms`, `batch_no`) VALUES
  (1, 1, 1, 'A', 0, 1, 10, 0, 42000,  'b20260920-01'),
  (1, 1, 2, 'B', 1, 0, 0,  0, 91000,  'b20260920-01'),
  (1, 1, 3, '2', 0, 0, 0,  0, 155000, 'b20260920-01'),
  (1, 1, 6, '2', 0, 1, 10, 0, 68000,  'b20260920-01'),
  -- 主观题：学生已作答；后台只记"待批阅"，不自动判分（is_correct / score 为 NULL，不计入得分）
  (1, 1, 101,
      '（1）Δ = (2k+1)² - 4(k²+k) = 1 > 0，所以总有两个不相等的实数根。（2）由韦达定理 x₁+x₂ = 2k+1、x₁x₂ = k²+k，代入得 k = 1 或 k = -2。',
      0, NULL, NULL, 1, 150000, 'b20260920-01');

-- ---------------- 7. 学生错题（3 条已确认 + 1 条待确认） ----------------
INSERT INTO `wrong_question`
  (`id`, `student_id`, `question_id`, `subject_id`, `kp_id`, `question_type`, `chapter`, `source`, `image_url`, `file_id`,
   `stem_snapshot`, `my_answer`, `correct_answer`, `recognize_status`, `wrong_reason`, `mastery`, `mastery_status`, `repeat_count`) VALUES
  (1, 1, 2, 1, 2, 'CHOICE', '一元二次方程', 'EXAM',  NULL, NULL,
      '方程 x² + 2x + 3 = 0 的根的情况是？', 'B', 'C', 1, '概念不清', 0.200, 0, 2),
  (2, 1, 3, 1, 2, 'FILL',   '一元二次方程', 'EXAM',  NULL, NULL,
      '若 x² - 4x + m = 0 有两个相等实根，则 m = ____。', '2', '4', 1, '计算失误', 0.400, 1, 1),
  (3, 1, 6, 1, 3, 'FILL',   '一元二次方程', 'PHOTO', '/upload/2026/09/demo-wrong-01.jpg', 1,
      '若一元二次方程 x² - 3x + k = 0 的两根之积为 2，则 k = ____。', '3', '2', 1, '概念不清', 0.100, 0, 1);

-- 一条"待确认"的拍照错题（演示"未确认不写入正式错题本"）
INSERT INTO `wrong_question`
  (`id`, `student_id`, `question_id`, `subject_id`, `kp_id`, `question_type`, `chapter`, `source`, `image_url`, `file_id`,
   `stem_snapshot`, `recognize_status`, `retry_count`) VALUES
  (4, 1, NULL, 1, NULL, NULL, NULL, 'PHOTO', '/upload/2026/09/demo-wrong-02.jpg', 2,
   '（OCR 识别中，待学生确认）', 0, 1);

-- 错题分类统计（只统计已确认且未删除的 3 条：2 填空 + 1 选择）
INSERT INTO `wrong_category` (`student_id`, `subject_id`, `type`, `chapter`, `cnt`) VALUES
  (1, 1, 'FILL',   '一元二次方程', 2),
  (1, 1, 'CHOICE', '一元二次方程', 1);

-- ---------------- 8. 学习方案 + 每日任务 + 打卡 ----------------
INSERT INTO `study_plan`
  (`id`, `student_id`, `period`, `goal`, `daily_min`, `creator_type`, `deferred_kps`, `status`) VALUES
  (1, 1, '2026-W38', '本周攻克"一元二次方程"的判别式与韦达定理，掌握度提到 0.6 以上', 30, 'AI', '7,8', 1);

INSERT INTO `plan_task`
  (`id`, `plan_id`, `kp_id`, `seq_no`, `task_type`, `question_cnt`, `done_cnt`, `plan_date`, `is_deferred`, `status`) VALUES
  (1, 1, 2, 1, 'PRACTICE', 5, 3, CURDATE(), 0, 1),
  (2, 1, 3, 2, 'PRACTICE', 5, 0, DATE_ADD(CURDATE(), INTERVAL 1 DAY), 0, 0),
  (3, 1, 1, 3, 'REVIEW',   0, 0, DATE_ADD(CURDATE(), INTERVAL 2 DAY), 0, 0);

INSERT INTO `plan_checkin` (`task_id`, `student_id`, `checkin_date`, `done_cnt`, `cost_min`, `remark`) VALUES
  (1, 1, CURDATE(), 3, 28, '判别式这题还是容易算错符号');

-- ---------------- 9. 学情报告（个人 + 班级，家长周报数据来源） ----------------
INSERT INTO `report`
  (`id`, `owner_id`, `type`, `period`, `wrong_total`, `total_cnt`, `correct_rate`, `weak_snapshot`, `suggestion`, `teacher_comment`, `teacher_comment_author_id`, `plan_rate`) VALUES
  (1, 1, 'PERSONAL', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.2},{"kpId":3,"kpName":"韦达定理","cnt":1,"mastery":0.1}]',
   '薄弱点在"根的判别式"：建议先背熟 Δ 与根的关系，再练 5 道同类题。',
   '本周作业完成情况良好，注意符号运算。', 2, 60.00),
  (2, 1, 'CLASS', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.25}]',
   '班级在"根的判别式"上错误率偏高，建议下周安排一次专项讲评。', NULL, NULL, NULL);

-- ---------------- 10. AI 答疑记录（家长只读，UC-P-07） ----------------
INSERT INTO `qa_record`
  (`student_id`, `question_id`, `kp_id`, `ask_text`, `ai_answer`, `audit_status`, `answered_at`) VALUES
  (1, 2, 2, '判别式为什么要和 0 比较？', '（AI 生成，仅供参考）Δ = b²-4ac 的符号决定抛物线与 x 轴的交点个数：Δ>0 两个交点即两个不等实根，Δ=0 相切即两个相等实根，Δ<0 无交点即无实根。', 1, NOW());

-- ---------------- 11. 会话与消息（家校沟通演示） ----------------
INSERT INTO `session` (`id`, `type`, `title`, `owner_id`, `last_msg_at`) VALUES
  (1, 'PRIVATE', NULL, 3, NOW()),
  (2, 'GROUP', '八年级 3 班家校群', 2, NOW());

INSERT INTO `session_member` (`session_id`, `user_id`) VALUES
  (1, 3), (1, 2), (2, 2), (2, 3);

INSERT INTO `message` (`session_id`, `sender_id`, `content`, `content_type`, `ref_student_id`, `read_flag`) VALUES
  (1, 2, '您好，本周孩子在"根的判别式"上错得比较多，建议周末再练几道。', 'CARD', 1, 0),
  (1, 3, '好的老师，我盯着他做完。', 'TEXT', NULL, 1),
  (2, 2, '各位家长，下周一交作业，截止时间周日 20:00。', 'TEXT', NULL, 0);

-- 演示群的旧公告作为历史消息，从新消息开始计未读。
UPDATE `session_member` SET `last_read_message_id` =
  (SELECT COALESCE(MAX(`id`), 0) FROM `message` WHERE `session_id` = 2) WHERE `session_id` = 2;

-- ---------------- 12. 通知与提醒 ----------------
INSERT INTO `notification`
  (`receiver_id`, `type`, `sub_type`, `title`, `content`, `biz_id`, `remind_at`, `read_flag`) VALUES
  (1, 'HOMEWORK', NULL,     '新作业：一元二次方程 · 基础巩固', '请在 7 天内完成，共 5 题。', 1, NULL, 0),
  (1, 'REMIND',   'PLAN',   '今天的学习计划还没完成', '还剩 2 道判别式练习题，加油！', 1, DATE_ADD(NOW(), INTERVAL 1 HOUR), 0),
  (3, 'WEEKLY',   NULL,     '孩子的学情周报已生成', '本周错题 3 道，薄弱点：根的判别式。', 1, NULL, 0),
  (3, 'REMIND',   'WRONG',  '提醒孩子复习错题', '您设置的复习提醒：每周日晚 19:00。', 1, DATE_ADD(NOW(), INTERVAL 2 DAY), 0);

-- ---------------- 13. 验证码（开发期直接查表代替真实短信） ----------------
INSERT INTO `sms_code` (`phone`, `code`, `scene`, `fail_count`, `expire_at`, `used`) VALUES
  ('13800000001', '123456', 'LOGIN', 0, DATE_ADD(NOW(), INTERVAL 5 MINUTE), 0);
