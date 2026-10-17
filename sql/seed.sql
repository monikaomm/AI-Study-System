-- =============================================================================
-- 初始数据（种子数据）
-- 执行顺序：create-database.sql（仅首次）→ schema.sql → 本文件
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
-- =============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 1;

-- ---------------- 1. 科目 ----------------
INSERT INTO `subject` (`id`, `name`, `grade_range`, `sort_no`) VALUES
  (1, '数学', '初中', 1),
  (2, '语文', '初中', 2),
  (3, '英语', '初中', 3);

-- ---------------- 2. 演示账号（密码统一 Test1234） ----------------
-- 哈希由 jBCrypt 生成：BCrypt.checkpw("Test1234", hash) = true（后端登录接口会再次验证）
INSERT INTO `user` (`id`, `phone`, `password_hash`, `role`, `nickname`, `status`, `token_version`) VALUES
  (1, '13800000001', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'STUDENT', '演示学生', 1, 1),
  (2, '13900000002', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'TEACHER', '演示教师', 1, 1),
  (3, '13700000003', '$2a$10$D3wdoakB.9eLPEzcRyoP1.QM7hufvEODzK9cuGMAcm2K4bLPhqRd6', 'PARENT',  '演示家长', 1, 1);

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

-- ---------------- 3. 演示班级 ----------------
INSERT INTO `clazz` (`id`, `name`, `grade`, `teacher_id`, `subject_id`, `invite_code`, `member_count`) VALUES
  (1, '八年级 3 班', '八年级', 2, 1, 'AB12CD', 1);

INSERT INTO `class_member` (`clazz_id`, `student_id`, `join_status`, `wrong_count`, `active_at`) VALUES
  (1, 1, 1, 3, NOW());

-- ---------------- 4. 知识点（数学 3 章 8 点 / 语文 2 章 3 点 / 英语 2 章 3 点） ----------------
INSERT INTO `knowledge_point` (`id`, `subject_id`, `parent_id`, `name`, `level`) VALUES
  (1,  1, NULL, '一元二次方程', 1),
  (2,  1, 1,    '根的判别式', 2),
  (3,  1, 1,    '韦达定理', 2),
  (4,  1, NULL, '全等三角形', 1),
  (5,  1, 4,    'SSS 判定', 2),
  (6,  1, 4,    'SAS 判定', 2),
  (7,  1, NULL, '一次函数', 1),
  (8,  1, 7,    '斜率与截距', 2),
  (9,  2, NULL, '文言文', 1),
  (10, 2, 9,    '实词释义', 2),
  (11, 2, NULL, '病句辨析', 1),
  (12, 3, NULL, '一般过去时', 1),
  (13, 3, 12,   '不规则动词', 2),
  (14, 3, NULL, '介词', 1);

-- ---------------- 5. 题库（31 题；chapter = 主知识点的顶层章名） ----------------
INSERT INTO `question`
  (`id`, `subject_id`, `kp_id`, `chapter`, `type`, `difficulty`, `stem`, `options`, `answer`, `analysis`, `source`, `creator_id`, `clazz_id`) VALUES
  -- 数学 · 原有 8 题（id 1~8 被错题 / 作答 / 作业引用，保持不变）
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
      '["A. 1","B. 2","C. 3","D. 0.5"]', 'B', '斜率 k = (3-1)/(2-1) = 2。', 'CLASS', 2, 1),
  -- 数学 · 新增 13 题
  (9, 1, 2, '一元二次方程', 'CHOICE', 2, '方程 x² - 6x + 9 = 0 的根的情况是？',
      '["A. 两个不相等实根","B. 两个相等实根","C. 无实根","D. 无法判断"]', 'B', 'Δ = 36 - 36 = 0，有两个相等实根。', 'PUBLIC', NULL, NULL),
  (10, 1, 3, '一元二次方程', 'FILL', 2, '方程 x² + 4x - 5 = 0 的两根之和为 ____。', NULL, '-4',
      '由韦达定理，两根之和 = -b/a = -4。', 'PUBLIC', NULL, NULL),
  (11, 1, 3, '一元二次方程', 'CHOICE', 3, '方程 2x² - 6x + 1 = 0 的两根之积为？',
      '["A. 1/2","B. 3","C. -3","D. 1"]', 'A', '两根之积 = c/a = 1/2。', 'PUBLIC', NULL, NULL),
  (12, 1, 1, '一元二次方程', 'FILL', 2, '方程 x² - 3x = 0 的解为 x₁ = 0，x₂ = ____。', NULL, '3',
      '提取公因式 x(x - 3) = 0，得 x = 0 或 x = 3。', 'PUBLIC', NULL, NULL),
  (13, 1, 1, '一元二次方程', 'CHOICE', 3, '用配方法解方程 x² + 6x + 5 = 0，配方后得到？',
      '["A. (x+3)² = 4","B. (x+3)² = 14","C. (x-3)² = 4","D. (x+6)² = 31"]', 'A', '两边加 9：x² + 6x + 9 = 4，即 (x+3)² = 4。', 'PUBLIC', NULL, NULL),
  (14, 1, 5, '全等三角形', 'CHOICE', 2, '已知 AB = DE，BC = EF，要用 SSS 判定 △ABC ≌ △DEF，还需添加的条件是？',
      '["A. AC = DF","B. ∠B = ∠E","C. ∠A = ∠D","D. ∠C = ∠F"]', 'A', 'SSS 要求三边分别相等，还缺第三边 AC = DF。', 'PUBLIC', NULL, NULL),
  (15, 1, 6, '全等三角形', 'CHOICE', 3, '已知 AB = DE，∠B = ∠E，要用 SAS 判定 △ABC ≌ △DEF，还需添加的条件是？',
      '["A. BC = EF","B. AC = DF","C. ∠A = ∠D","D. ∠C = ∠F"]', 'A', 'SAS 要求两边及其夹角相等，∠B 是 AB 与 BC 的夹角，故需 BC = EF。', 'PUBLIC', NULL, NULL),
  (16, 1, 6, '全等三角形', 'CHOICE', 2, '下列条件中，不能判定两个三角形全等的是？',
      '["A. 三边分别相等","B. 两边及其夹角分别相等","C. 两角及其夹边分别相等","D. 三个角分别相等"]', 'D', '三个角分别相等只能判定相似，不能判定全等。', 'PUBLIC', NULL, NULL),
  (17, 1, 8, '一次函数', 'FILL', 2, '一次函数 y = -3x + 2 的斜率是 ____。', NULL, '-3',
      'y = kx + b 中 k 为斜率，此处 k = -3。', 'PUBLIC', NULL, NULL),
  (18, 1, 7, '一次函数', 'CHOICE', 2, '下列函数中，y 随 x 增大而减小的是？',
      '["A. y = 2x + 1","B. y = -x + 3","C. y = x","D. y = 3x - 2"]', 'B', 'k < 0 时 y 随 x 增大而减小，只有 B 的 k = -1。', 'PUBLIC', NULL, NULL),
  (19, 1, 8, '一次函数', 'FILL', 3, '直线 y = 2x + b 经过点 (1, 5)，则 b = ____。', NULL, '3',
      '代入得 5 = 2×1 + b，解得 b = 3。', 'PUBLIC', NULL, NULL),
  (20, 1, 7, '一次函数', 'CHOICE', 4, '一次函数 y = kx + b 的图象经过第一、二、四象限，则？',
      '["A. k > 0，b > 0","B. k < 0，b > 0","C. k > 0，b < 0","D. k < 0，b < 0"]', 'B', '经过二、四象限说明 k < 0；与 y 轴交于正半轴说明 b > 0。', 'PUBLIC', NULL, NULL),
  (21, 1, 2, '一元二次方程', 'MULTI', 3, '下列方程中，有两个不相等实数根的是？（多选）',
      '["A. x² - 2x - 3 = 0","B. x² + x + 1 = 0","C. x² - 4 = 0","D. x² - 2x + 1 = 0"]', 'AC',
      'A：Δ = 16 > 0；B：Δ = -3 < 0；C：Δ = 16 > 0；D：Δ = 0。故选 A、C。', 'PUBLIC', NULL, NULL),
  -- 语文 · 4 题
  (22, 2, 10, '文言文', 'CHOICE', 2, '“学而时习之”中“时”的意思是？',
      '["A. 按时、时常","B. 时间","C. 时代","D. 有时"]', 'A', '“时”在此作状语，意为按时、时常。', 'PUBLIC', NULL, NULL),
  (23, 2, 10, '文言文', 'CHOICE', 3, '“温故而知新”中“故”的意思是？',
      '["A. 旧的知识","B. 所以","C. 原因","D. 故意"]', 'A', '“故”指学过的旧知识，“新”指新的理解与体会。', 'PUBLIC', NULL, NULL),
  (24, 2, 11, '病句辨析', 'CHOICE', 2, '下列句子中没有语病的一项是？',
      '["A. 通过这次活动，使我们增长了见识。","B. 我们要养成良好的学习习惯。","C. 他的写作水平明显改进了。","D. 能否保持乐观，是身体健康的重要保证。"]', 'B',
      'A 缺主语；C 搭配不当，应为“提高”；D 两面对一面。', 'PUBLIC', NULL, NULL),
  (25, 2, 10, '文言文', 'FILL', 2, '“三人行，必有我师焉”出自《____》。', NULL, '论语',
      '出自《论语·述而》。', 'PUBLIC', NULL, NULL),
  -- 英语 · 5 题
  (26, 3, 13, '一般过去时', 'CHOICE', 1, 'The past tense of "go" is ____.',
      '["A. goed","B. went","C. gone","D. going"]', 'B', 'go 是不规则动词，过去式为 went，过去分词为 gone。', 'PUBLIC', NULL, NULL),
  (27, 3, 12, '一般过去时', 'CHOICE', 2, 'I ____ my homework yesterday evening.',
      '["A. do","B. did","C. does","D. have done"]', 'B', 'yesterday evening 表示过去时间，用一般过去时 did。', 'PUBLIC', NULL, NULL),
  (28, 3, 13, '一般过去时', 'FILL', 2, 'The past tense of "buy" is ____.', NULL, 'bought',
      'buy 是不规则动词，过去式为 bought。', 'PUBLIC', NULL, NULL),
  (29, 3, 14, '介词', 'CHOICE', 2, 'The meeting will start ____ 9 o''clock.',
      '["A. in","B. on","C. at","D. for"]', 'C', '具体钟点前用 at。', 'PUBLIC', NULL, NULL),
  (30, 3, 14, '介词', 'CHOICE', 2, 'My birthday is ____ May 5th.',
      '["A. in","B. on","C. at","D. of"]', 'B', '具体某一天前用 on。', 'PUBLIC', NULL, NULL),
  -- 主观题 · 演示"教师人工批阅"（id 从 101 起：避开 1~30，那些 id 已被错题 / 作答 / 作业引用）
  (101, 1, 2, '一元二次方程', 'SUBJECTIVE', 3,
      '已知关于 x 的一元二次方程 x² - (2k+1)x + k² + k = 0。（1）求证：无论 k 取何实数，方程总有两个不相等的实数根；（2）若方程的两根为 x₁、x₂，且 x₁² + x₂² = 5，求 k 的值。',
      NULL,
      '（1）Δ = 1 > 0，故对任意实数 k 方程总有两个不相等的实数根。（2）k = 1 或 k = -2。',
      '（1）Δ = (2k+1)² - 4(k²+k) = 1 > 0 恒成立。（2）由韦达定理 x₁+x₂ = 2k+1、x₁x₂ = k²+k，故 x₁²+x₂² = (x₁+x₂)² - 2x₁x₂ = 2k²+2k+1 = 5，解得 k = 1 或 k = -2。',
      'PUBLIC', NULL, NULL);

-- 题目-知识点关联（每题一个主知识点，与 question.kp_id 一致）
INSERT INTO `question_kp` (`question_id`, `kp_id`, `is_primary`) VALUES
  (1, 3, 1), (2, 2, 1), (3, 2, 1), (4, 5, 1), (5, 8, 1), (6, 3, 1), (7, 1, 1), (8, 8, 1),
  (9, 2, 1), (10, 3, 1), (11, 3, 1), (12, 1, 1), (13, 1, 1), (14, 5, 1), (15, 6, 1), (16, 6, 1),
  (17, 8, 1), (18, 7, 1), (19, 8, 1), (20, 7, 1), (21, 2, 1),
  (22, 10, 1), (23, 10, 1), (24, 11, 1), (25, 10, 1),
  (26, 13, 1), (27, 12, 1), (28, 13, 1), (29, 14, 1), (30, 14, 1), (101, 2, 1);

-- 题目审核记录（教师自建的第 8 题已提交，待管理员审核）
INSERT INTO `question_audit` (`question_id`, `submitter_id`, `auditor_id`, `status`, `opinion`, `submit_at`, `audit_at`) VALUES
  (8, 2, NULL, 'PENDING', NULL, NOW(), NULL);

-- ---------------- 6. 文件记录（错题原图，演示越权防护与 OCR 重试） ----------------
INSERT INTO `file_record`
  (`id`, `owner_id`, `biz_type`, `url`, `orig_name`, `mime_type`, `size_bytes`, `batch_id`, `retry_count`) VALUES
  (1, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-01.jpg', 'IMG_0001.jpg', 'image/jpeg', 1834523, 'b20260921-01', 0),
  (2, 1, 'WRONG_PHOTO', '/upload/2026/09/demo-wrong-02.jpg', 'IMG_0002.jpg', 'image/jpeg', 2097152, 'b20260921-01', 1);

-- ---------------- 7. 演示作业（教师已发布，已分层） ----------------
INSERT INTO `paper`
  (`id`, `type`, `title`, `creator_id`, `clazz_id`, `layer`, `total_score`, `deadline`, `status`, `publish_at`, `submit_count`, `student_total`) VALUES
  (1, 'HOMEWORK', '一元二次方程 · 基础巩固', 2, 1, 'BASIC', 50, DATE_ADD(NOW(), INTERVAL 7 DAY), 1, NOW(), 1, 1);

INSERT INTO `paper_question` (`paper_id`, `question_id`, `seq`, `score`) VALUES
  (1, 1, 1, 10), (1, 2, 2, 10), (1, 3, 3, 10), (1, 6, 4, 10), (1, 101, 5, 10);

INSERT INTO `paper_student` (`paper_id`, `student_id`, `layer`, `assign_type`, `submit_status`, `submit_at`, `score`) VALUES
  (1, 1, 'BASIC', 'MANUAL', 1, NOW(), 20);

-- ---------------- 8. 作答记录（paper_question 共 5 题，5 条全部作答：4 条已判分 2 对 2 错共 20 分 + 1 条主观题待批阅） ----------------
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

-- ---------------- 9. 学生错题（3 条已确认 + 1 条待确认） ----------------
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

-- ---------------- 10. 学习方案 + 每日任务 + 打卡 ----------------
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

-- ---------------- 11. 学情报告（个人 + 班级，家长周报数据来源） ----------------
INSERT INTO `report`
  (`id`, `owner_id`, `type`, `period`, `wrong_total`, `total_cnt`, `correct_rate`, `weak_snapshot`, `suggestion`, `teacher_comment`, `plan_rate`) VALUES
  (1, 1, 'PERSONAL', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.2},{"kpId":3,"kpName":"韦达定理","cnt":1,"mastery":0.1}]',
   '薄弱点在"根的判别式"：建议先背熟 Δ 与根的关系，再练 5 道同类题。',
   '本周作业完成情况良好，注意符号运算。', 60.00),
  (2, 1, 'CLASS', 'WEEK', 3, 3, 33.33,
   '[{"kpId":2,"kpName":"根的判别式","cnt":2,"mastery":0.25}]',
   '班级在"根的判别式"上错误率偏高，建议下周安排一次专项讲评。', NULL, NULL);

-- ---------------- 12. AI 答疑记录（家长只读，UC-P-07） ----------------
INSERT INTO `qa_record`
  (`student_id`, `question_id`, `kp_id`, `ask_text`, `ai_answer`, `audit_status`, `answered_at`) VALUES
  (1, 2, 2, '判别式为什么要和 0 比较？', '（AI 生成，仅供参考）Δ = b²-4ac 的符号决定抛物线与 x 轴的交点个数：Δ>0 两个交点即两个不等实根，Δ=0 相切即两个相等实根，Δ<0 无交点即无实根。', 1, NOW());

-- ---------------- 13. 会话与消息（家校沟通演示） ----------------
INSERT INTO `session` (`id`, `type`, `title`, `owner_id`, `last_msg_at`) VALUES
  (1, 'PRIVATE', NULL, 3, NOW()),
  (2, 'GROUP', '八年级 3 班家校群', 2, NOW());

INSERT INTO `session_member` (`session_id`, `user_id`) VALUES
  (1, 3), (1, 2), (2, 2), (2, 3);

INSERT INTO `message` (`session_id`, `sender_id`, `content`, `content_type`, `ref_student_id`, `read_flag`) VALUES
  (1, 2, '您好，本周孩子在"根的判别式"上错得比较多，建议周末再练几道。', 'CARD', 1, 0),
  (1, 3, '好的老师，我盯着他做完。', 'TEXT', NULL, 1),
  (2, 2, '各位家长，下周一交作业，截止时间周日 20:00。', 'TEXT', NULL, 0);

-- ---------------- 14. 通知与提醒 ----------------
INSERT INTO `notification`
  (`receiver_id`, `type`, `sub_type`, `title`, `content`, `biz_id`, `remind_at`, `read_flag`) VALUES
  (1, 'HOMEWORK', NULL,     '新作业：一元二次方程 · 基础巩固', '请在 7 天内完成，共 5 题。', 1, NULL, 0),
  (1, 'REMIND',   'PLAN',   '今天的学习计划还没完成', '还剩 2 道判别式练习题，加油！', 1, DATE_ADD(NOW(), INTERVAL 1 HOUR), 0),
  (3, 'WEEKLY',   NULL,     '孩子的学情周报已生成', '本周错题 3 道，薄弱点：根的判别式。', 1, NULL, 0),
  (3, 'REMIND',   'WRONG',  '提醒孩子复习错题', '您设置的复习提醒：每周日晚 19:00。', 1, DATE_ADD(NOW(), INTERVAL 2 DAY), 0);

-- ---------------- 15. 验证码（开发期直接查表代替真实短信） ----------------
INSERT INTO `sms_code` (`phone`, `code`, `scene`, `fail_count`, `expire_at`, `used`) VALUES
  ('13800000001', '123456', 'LOGIN', 0, DATE_ADD(NOW(), INTERVAL 5 MINUTE), 0);
