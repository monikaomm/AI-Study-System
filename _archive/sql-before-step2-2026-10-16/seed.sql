-- =============================================================================
-- 初始数据（种子数据）
-- 执行顺序：先 schema.sql，再本文件
-- 覆盖范围：三端都能立刻登录并看到数据 —— 学生有错题/方案/打卡/答疑，
--           教师有班级/题库/作业/学情，家长有绑定/周报/提醒
-- =============================================================================

USE study_plan;
SET NAMES utf8mb4;

-- ---------------- 1. 科目 ----------------
INSERT INTO `subject` (`id`, `name`, `grade_range`, `sort_no`) VALUES
  (1, '数学', '初中', 1),
  (2, '语文', '初中', 2),
  (3, '英语', '初中', 3);

-- ---------------- 2. 教师任教信息（UC-T-01） ----------------
INSERT INTO `teacher_subject` (`teacher_id`, `subject_id`, `school`, `cert_status`) VALUES
  (2, 1, '演示中学', 2);

-- ---------------- 3. 知识点（数学树：3 章 → 8 个知识点） ----------------
INSERT INTO `knowledge_point` (`id`, `subject_id`, `parent_id`, `name`, `level`) VALUES
  (1, 1, NULL, '一元二次方程', 1),
  (2, 1, 1,    '根的判别式', 2),
  (3, 1, 1,    '韦达定理', 2),
  (4, 1, NULL, '全等三角形', 1),
  (5, 1, 4,    'SSS 判定', 2),
  (6, 1, 4,    'SAS 判定', 2),
  (7, 1, NULL, '一次函数', 1),
  (8, 1, 7,    '斜率与截距', 2);

-- ---------------- 4. 演示账号（密码统一 Test1234） ----------------
-- 哈希由 jBCrypt 生成并自检：BCrypt.checkpw("Test1234", hash) = true
INSERT INTO `user` (`id`, `phone`, `password_hash`, `role`, `nickname`, `status`, `token_version`) VALUES
  (1, '13800000001', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'STUDENT', '演示学生', 1, 1),
  (2, '13900000002', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'TEACHER', '演示教师', 1, 1),
  (3, '13700000003', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'PARENT',  '演示家长', 1, 1);

INSERT INTO `student_profile`
  (`user_id`, `real_name`, `student_no`, `grade`, `school`, `gender`, `parent_hint`) VALUES
  (1, '演示学生', 'S2026001', '八年级', '演示中学', 1, '八年级三班的演示学生');

-- 家长已绑定学生（BOUND）
INSERT INTO `family_binding`
  (`parent_id`, `student_id`, `relation`, `relation_remark`, `status`, `bound_at`, `visibility_scope`) VALUES
  (3, 1, '母亲', '演示学生的妈妈', 'BOUND', NOW(), '{"wrong":true,"report":true,"plan":true,"qa":false}');

-- 学情可见范围设置（UC-C-07）：答疑记录暂不开放给家长
INSERT INTO `user_visibility` (`student_id`, `parent_id`, `scope_json`) VALUES
  (1, NULL, '{"wrong":true,"report":true,"plan":true,"qa":false}');

-- ---------------- 5. 演示班级 ----------------
INSERT INTO `clazz` (`id`, `name`, `grade`, `teacher_id`, `subject_id`, `invite_code`, `member_count`) VALUES
  (1, '八年级 3 班', '八年级', 2, 1, 'AB12CD', 1);

INSERT INTO `class_member` (`clazz_id`, `student_id`, `join_status`, `wrong_count`, `active_at`) VALUES
  (1, 1, 1, 3, NOW());

-- ---------------- 6. 示例题目（8 题，含不同题型与难度） ----------------
INSERT INTO `question`
  (`id`, `subject_id`, `kp_id`, `chapter`, `type`, `difficulty`, `stem`, `options`, `answer`, `analysis`, `source`, `creator_id`, `clazz_id`) VALUES
  (1, 1, 3, '一元二次方程', 'CHOICE', 2, '方程 x² - 5x + 6 = 0 的两根之和是多少？',
      '["A. 5","B. 6","C. -5","D. 1"]', 'A', '由韦达定理，两根之和等于一次项系数的相反数，即 5。', 'PUBLIC', NULL, NULL),
  (2, 1, 2, '一元二次方程', 'CHOICE', 3, '方程 x² + 2x + 3 = 0 的根的情况是？',
      '["A. 两个不相等实根","B. 两个相等实根","C. 无实根","D. 无法判断"]', 'C', '判别式 Δ = 2² - 4×1×3 = -8 < 0，故无实根。', 'PUBLIC', NULL, NULL),
  (3, 1, 2, '一元二次方程', 'FILL', 2, '若 x² - 4x + m = 0 有两个相等实根，则 m = ____。', NULL, '4',
      '两根相等要求 Δ = 16 - 4m = 0，解得 m = 4。', 'PUBLIC', NULL, NULL),
  (4, 1, 5, '全等三角形', 'CHOICE', 2, '两个三角形满足三边分别相等，可否判定全等？',
      '["A. 可以（SSS）","B. 不可以","C. 需再加条件","D. 只能判定相似"]', 'A', '三边分别相等即 SSS 判定，可判定全等。', 'PUBLIC', NULL, NULL),
  (5, 1, 8, '一次函数', 'CHOICE', 3, '一次函数 y = 2x - 3 的图象与 y 轴交点坐标为？',
      '["A. (0, -3)","B. (-3, 0)","C. (0, 3)","D. (1.5, 0)"]', 'A', '令 x = 0，得 y = -3，故交点为 (0, -3)。', 'PUBLIC', NULL, NULL),
  (6, 1, 3, '一元二次方程', 'FILL', 4, '若一元二次方程 x² - 3x + k = 0 的两根之积为 2，则 k = ____。', NULL, '2',
      '由韦达定理，两根之积等于常数项，即 k = 2。', 'PUBLIC', NULL, NULL),
  (7, 1, 1, '一元二次方程', 'CHOICE', 1, '下列哪个是方程 x² = 9 的解？',
      '["A. 3","B. 9","C. 18","D. 81"]', 'A', 'x² = 9 的解为 x = ±3，选项中只有 3。', 'PUBLIC', NULL, NULL),
  (8, 1, 8, '一次函数', 'CHOICE', 3, '已知一次函数过点 (1, 1) 与 (2, 3)，其斜率为？',
      '["A. 1","B. 2","C. 3","D. 0.5"]', 'B', '斜率 k = (3-1)/(2-1) = 2。', 'CLASS', 2, 1);

-- 题目-知识点关联（is_primary 标出主知识点）
INSERT INTO `question_kp` (`question_id`, `kp_id`, `is_primary`) VALUES
  (1, 3, 1), (2, 2, 1), (3, 2, 1), (4, 5, 1), (5, 8, 1), (6, 3, 1), (7, 1, 1), (8, 8, 1);

-- 题目审核记录（教师自建的第 8 题已通过审核）
INSERT INTO `question_audit` (`question_id`, `submitter_id`, `auditor_id`, `status`, `opinion`, `submit_at`, `audit_at`) VALUES
  (8, 2, NULL, 'PENDING', NULL, NOW(), NULL);

-- ---------------- 7. 文件记录（错题原图，演示越权防护与 OCR 重试） ----------------
INSERT INTO `file_record`
  (`id`, `owner_id`, `biz_type`, `url`, `orig_name`, `mime_type`, `size_bytes`, `batch_id`, `retry_count`) VALUES
  (1, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-01.jpg', 'IMG_0001.jpg', 'image/jpeg', 1834523, 'b20260921-01', 0),
  (2, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-02.jpg', 'IMG_0002.jpg', 'image/jpeg', 2097152, 'b20260921-01', 1);

-- ---------------- 8. 学生错题（3 条，供错题本 / 弱项分析 / 家长端演示） ----------------
INSERT INTO `wrong_question`
  (`student_id`, `question_id`, `subject_id`, `kp_id`, `question_type`, `chapter`, `source`, `image_url`, `file_id`,
   `my_answer`, `correct_answer`, `recognize_status`, `wrong_reason`, `mastery`, `mastery_status`, `repeat_count`) VALUES
  (1, 2, 1, 2, 'CHOICE', '一元二次方程', 'EXAM',   NULL, NULL, 'B', 'C', 1, '概念不清', 0.200, 0, 2),
  (1, 3, 1, 2, 'FILL',   '一元二次方程', 'EXAM',   NULL, NULL, '2', '4', 1, '计算失误', 0.400, 1, 1),
  (1, 6, 1, 3, 'FILL',   '一元二次方程', 'PHOTO',  '/upload/2026/09/demo-wrong-01.jpg', 1, '3', '2', 1, '概念不清', 0.100, 0, 1);

-- 一条"待确认"的拍照错题（演示"未确认不写入正式错题本"）
INSERT INTO `wrong_question`
  (`student_id`, `question_id`, `subject_id`, `kp_id`, `question_type`, `chapter`, `source`, `image_url`, `file_id`,
   `stem_snapshot`, `recognize_status`, `retry_count`) VALUES
  (1, NULL, 1, NULL, NULL, NULL, 'PHOTO', '/upload/2026/09/demo-wrong-02.jpg', 2,
   '（OCR 识别中，待学生确认）', 0, 1);

-- 错题分类统计（与上面已确认的 3 条对应：2 填空 + 1 选择）
INSERT INTO `wrong_category` (`student_id`, `subject_id`, `type`, `chapter`, `cnt`) VALUES
  (1, 1, 'FILL',   '一元二次方程', 2),
  (1, 1, 'CHOICE', '一元二次方程', 1);

-- ---------------- 9. 作答记录（paper_question 共 4 题，4 条全部作答，2 对 2 错，共 20 分） ----------------
INSERT INTO `answer_record`
  (`student_id`, `paper_id`, `question_id`, `answer`, `is_uncertain`, `is_correct`, `score`, `grade_status`, `cost_ms`, `batch_no`) VALUES
  (1, 1, 1, 'A', 0, 1, 10, 0, 42000,  'b20260920-01'),
  (1, 1, 2, 'B', 1, 0, 0,  0, 91000,  'b20260920-01'),
  (1, 1, 3, '2', 0, 0, 0,  0, 155000, 'b20260920-01'),
  (1, 1, 6, '2', 0, 1, 10, 0, 68000,  'b20260920-01');

-- ---------------- 10. 演示作业（教师已发布，已分层） ----------------
INSERT INTO `paper`
  (`id`, `type`, `title`, `creator_id`, `clazz_id`, `layer`, `total_score`, `deadline`, `status`, `publish_at`, `submit_count`, `student_total`) VALUES
  (1, 'HOMEWORK', '一元二次方程 · 基础巩固', 2, 1, 'BASIC', 40, DATE_ADD(NOW(), INTERVAL 7 DAY), 1, NOW(), 1, 1);

INSERT INTO `paper_question` (`paper_id`, `question_id`, `seq`, `score`) VALUES
  (1, 1, 1, 10), (1, 2, 2, 10), (1, 3, 3, 10), (1, 6, 4, 10);

INSERT INTO `paper_student` (`paper_id`, `student_id`, `layer`, `assign_type`, `submit_status`, `submit_at`, `score`) VALUES
  (1, 1, 'BASIC', 'MANUAL', 1, NOW(), 20);

-- ---------------- 11. 学习方案 + 每日任务 + 打卡 ----------------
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

-- ---------------- 12. 学情报告（个人 + 班级，家长周报数据来源） ----------------
INSERT INTO `report`
  (`owner_id`, `type`, `period`, `wrong_total`, `total_cnt`, `correct_rate`, `weak_snapshot`, `suggestion`, `teacher_comment`, `plan_rate`) VALUES
  (1, 'PERSONAL', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.2},{"kpId":3,"kpName":"韦达定理","cnt":1,"mastery":0.1}]',
   '薄弱点在"根的判别式"：建议先背熟 Δ 与根的关系，再练 5 道同类题。',
   '本周作业完成情况良好，注意符号运算。', 60.00),
  (1, 'CLASS', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.25}]',
   '班级在"根的判别式"上错误率偏高，建议下周安排一次专项讲评。', NULL, NULL);

-- ---------------- 13. AI 答疑记录（家长只读，UC-P-07） ----------------
INSERT INTO `qa_record`
  (`student_id`, `question_id`, `kp_id`, `ask_text`, `ai_answer`, `audit_status`, `answered_at`) VALUES
  (1, 2, 2, '判别式为什么要和 0 比较？', '（AI 生成，仅供参考）Δ = b²-4ac 的符号决定抛物线与 x 轴的交点个数：Δ>0 两个交点即两个不等实根，Δ=0 相切即两个相等实根，Δ<0 无交点即无实根。', 1, NOW());

-- ---------------- 14. 会话与消息（家校沟通演示） ----------------
INSERT INTO `session` (`id`, `type`, `title`, `owner_id`, `last_msg_at`) VALUES
  (1, 'PRIVATE', NULL, 3, NOW()),
  (2, 'GROUP', '八年级 3 班家校群', 2, NOW());

INSERT INTO `session_member` (`session_id`, `user_id`) VALUES
  (1, 3), (1, 2), (2, 2), (2, 3);

INSERT INTO `message` (`session_id`, `sender_id`, `content`, `content_type`, `ref_student_id`, `read_flag`) VALUES
  (1, 2, '您好，本周孩子在"根的判别式"上错得比较多，建议周末再练几道。', 'CARD', 1, 0),
  (1, 3, '好的老师，我盯着他做完。', 'TEXT', NULL, 1),
  (2, 2, '各位家长，下周一交作业，截止时间周日 20:00。', 'TEXT', NULL, 0);

-- ---------------- 15. 通知与提醒 ----------------
INSERT INTO `notification`
  (`receiver_id`, `type`, `sub_type`, `title`, `content`, `biz_id`, `remind_at`, `read_flag`) VALUES
  (1, 'HOMEWORK', NULL,     '新作业：一元二次方程 · 基础巩固', '请在 7 天内完成，共 4 题。', 1, NULL, 0),
  (1, 'REMIND',   'PLAN',   '今天的学习计划还没完成', '还剩 2 道判别式练习题，加油！', 1, DATE_ADD(NOW(), INTERVAL 1 HOUR), 0),
  (3, 'WEEKLY',   NULL,     '孩子的学情周报已生成', '本周错题 3 道，薄弱点：根的判别式。', 1, NULL, 0),
  (3, 'REMIND',   'WRONG',  '提醒孩子复习错题', '您设置的复习提醒：每周日晚 19:00。', 1, DATE_ADD(NOW(), INTERVAL 2 DAY), 0);

-- ---------------- 16. 验证码（开发期直接查表代替真实短信） ----------------
INSERT INTO `sms_code` (`phone`, `code`, `scene`, `fail_count`, `expire_at`, `used`) VALUES
  ('13800000001', '123456', 'LOGIN', 0, DATE_ADD(NOW(), INTERVAL 5 MINUTE), 0);
