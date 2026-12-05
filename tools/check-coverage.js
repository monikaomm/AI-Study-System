/**
 * 三端用例 → 数据表 覆盖度核对。
 * 数据来源：docs/01 的用例清单 + docs/03 的规约；表来自 sql/schema.sql。
 *
 * ⚠ 编号唯一权威源 = docs/01（与已交付的 docs/diagrams/01-总体用例图.drawio 逐条一致）。
 *   docs/03、sql/README.md 里的 UC 编号如有出入，一律以 docs/01 为准回改，不要反向修改本表。
 *
 * 运行：node tools/check-coverage.js
 */
const fs = require('fs');
const path = require('path');

const schema = fs.readFileSync(path.join(__dirname, '..', 'sql', 'schema.sql'), 'utf8');
const tables = [...schema.matchAll(/CREATE TABLE\s+`([^`]+)`/g)].map((m) => m[1]);
const has = (t) => tables.includes(t);
const cols = (t) => {
  const m = new RegExp('CREATE TABLE\\s+`' + t + '`\\s*\\(([\\s\\S]*?)\\n\\)\\s*ENGINE').exec(schema);
  if (!m) return [];
  return [...m[1].matchAll(/^\s*`([^`]+)`\s+[A-Za-z]/gm)].map((x) => x[1]);
};

// 每条：用例编号 / 名称 / 主要由哪些表支撑 / 备注
const UC = [
  // ---------- 公共 ----------
  ['UC-C-01', '注册（手机号+验证码）', ['user', 'sms_code'], ''],
  ['UC-C-02', '登录', ['user'], 'fail_count / locked_until 已支持风控'],
  ['UC-C-03', '忘记密码/找回', ['user', 'sms_code'], ''],
  ['UC-C-04', '账号管理（资料/头像/改密/注销）', ['user'], '注销用 status + deleted_at'],
  ['UC-C-05', '消息中心与通知', ['notification'], 'remind_at / sub_type 支撑学习提醒'],
  ['UC-C-06', '通讯（私聊/群聊/社区）', ['session', 'session_member', 'message'], ''],
  ['UC-C-09', '邮箱注册与登录', ['user', 'email_code'], 'email 与 phone 并列，二选一作账号'],
  ['UC-C-07', '设置与隐私（学情可见范围）', ['user_visibility', 'family_binding'], 'visibility_scope / scope_json 控制家长可见范围'],
  ['UC-C-08', '后台管理（用户/题源/审核/风控）', ['user', 'question', 'question_audit'], '审核流水见 question_audit'],

  // ---------- 学生端 ----------
  ['UC-S-01', '注册/登录', ['user', 'student_profile', 'sms_code'], ''],
  ['UC-S-02', '做题（刷题）', ['question', 'paper', 'paper_question', 'answer_record', 'wrong_question'], ''],
  ['UC-S-03', '成绩查询', ['answer_record', 'paper', 'report'], ''],
  ['UC-S-04', '错题整理', ['wrong_question', 'wrong_category'], ''],
  ['UC-S-05', '拍照录题（AI 识别）', ['wrong_question', 'question', 'question_kp', 'file_record'], 'recognize_status 待确认/已确认；file_record 存原图与 OCR 重试队列'],
  ['UC-S-06', '错题重做与举一反三', ['wrong_question', 'answer_record', 'question_kp'], 'mastery / mastery_status 回写'],
  ['UC-S-07', '错题本查看与导出', ['wrong_question'], '导出为前端行为，无需表'],
  ['UC-S-08', '弱项分析', ['wrong_question', 'wrong_category', 'knowledge_point', 'report'], 'kp_id 为空时归入"未分类"'],
  ['UC-S-09', '生成/查看个性化学习方案', ['study_plan', 'plan_task', 'knowledge_point'], 'creator_type 区分 AI 生成/学生调整'],
  ['UC-S-10', '执行学习计划与打卡', ['plan_task', 'plan_checkin', 'study_plan'], 'plan_checkin 存每次打卡，支持打卡日历'],
  ['UC-S-11', '加入班级', ['clazz', 'class_member', 'class_join_request'], 'invite_code + 申请待确认'],
  ['UC-S-12', '我的作业', ['paper', 'paper_question', 'paper_student', 'answer_record'], 'paper_student 记录个人分层与提交状态'],
  ['UC-S-13', 'AI 讲解答疑', ['qa_record'], ''],
  ['UC-S-14', '学习数据与成长档案', ['answer_record', 'wrong_question', 'report', 'plan_checkin'], '打卡记录支撑"连续学习天数"'],
  ['UC-S-15', '拍题问 AI', ['qa_record', 'user'], '复用答疑记录表，与文字提问共用限流'],

  // ---------- 教师端 ----------
  ['UC-T-01', '注册/登录', ['user', 'teacher_subject'], '教师需选任教学科与学校'],
  ['UC-T-02', '班级管理', ['clazz', 'class_member', 'class_join_request'], '加入申请待教师确认'],
  ['UC-T-03', '班级错题集合', ['wrong_question', 'class_member'], '靠 class_member 关联本班学生'],
  ['UC-T-04', '班级学情分析', ['report', 'wrong_question', 'knowledge_point', 'class_member'], 'report.type=CLASS'],
  ['UC-T-05', '学生个人学情', ['report', 'wrong_question', 'student_profile'], ''],
  ['UC-T-06', '智能组卷', ['paper', 'paper_question', 'question'], ''],
  ['UC-T-07', '分层布置作业', ['paper', 'paper_question', 'paper_student', 'notification'], 'paper_student 记录每人的层与提交状态'],
  ['UC-T-08', '作业批改与讲评', ['answer_record', 'paper', 'paper_student'], 'grade_status / graded_at 支撑主观题批阅'],
  ['UC-T-09', '班级专属题库', ['question'], 'source=CLASS + clazz_id'],
  ['UC-T-10', '上传/审核题目', ['question', 'question_audit', 'file_record'], '审核流水见 question_audit'],
  ['UC-T-11', '通讯', ['session', 'session_member', 'message'], ''],
  ['UC-T-12', '家校沟通', ['session', 'message', 'notification'], '消息可带学情卡片（content_type=CARD）'],
  ['UC-T-13', '教学数据导出', ['report', 'wrong_question'], '导出为前端行为'],
  ['UC-T-14', '拍照导入试卷（整卷识别）', ['question', 'question_kp', 'knowledge_point'], '识别结果不落库，确认后才写 question'],
  ['UC-T-15', '老师自带 AI Key', ['ai_config', 'user'], '密钥 AES-GCM 加密存储，一师一行'],
  ['UC-T-16', '考试成绩录入与预警', ['exam', 'exam_score', 'class_member'], '分数落 exam_score，预警在服务层算'],

  // ---------- 家长端 ----------
  ['UC-P-01', '注册/登录/忘记密码', ['user', 'sms_code'], 'token_version 支撑重置后旧 JWT 失效'],
  ['UC-P-02', '绑定/解绑学生账号', ['family_binding', 'student_profile', 'notification'], 'student_no 可凭学号绑定；expire_at 管 24h 超时'],
  ['UC-P-03', '通知与学情互动', ['notification', 'family_binding'], ''],
  ['UC-P-04', '学情监控与报告', ['report', 'study_plan', 'wrong_question', 'user_visibility'], '受可见范围约束；周报每周一 08:00 生成'],
  ['UC-P-05', '错题管理（查看/打印）', ['wrong_question'], '只读 + 打印；导出为前端行为'],
  ['UC-P-06', '学习方案监督（不可调整）', ['study_plan', 'plan_task', 'notification'], '家长无写权限，靠接口鉴权；提醒用 notification'],
  ['UC-P-07', '查看答疑记录（只读）', ['qa_record', 'user_visibility'], '受 scope.qa 开关约束'],
  ['UC-P-08', '家校沟通', ['session', 'message'], ''],
  ['UC-P-09', '账户管理（多孩子切换）', ['family_binding'], '同一家长最多绑 5 名学生'],
  ['UC-P-10', '消息反馈', ['notification', 'message'], '对教师反馈回复/确认'],

  // ---------- 管理员（docs/01 第七章，P2，实现上用假数据） ----------
  ['UC-A-01', '用户管理（查询/封禁/解封/重置密码）', ['user'], 'status 封禁 + deleted_at 注销'],
  ['UC-A-02', '公共题源接入与审核', ['question', 'question_audit'], 'source=PUBLIC + 审核流水'],
  ['UC-A-03', '知识点体系维护（树形增删改）', ['knowledge_point'], 'parent_id 树形；subject 仍是隐式字典表'],
  ['UC-A-04', 'AI 能力配置与识别质量监控', ['file_record', 'question'], 'file_record 存上传元数据与 OCR 重试队列'],
  ['UC-A-05', '班级/学校归属维护、公告发布', ['clazz', 'notification'], '公告走 notification'],
  ['UC-A-06', '内容审核（社区/聊天违规内容）', ['message', 'session'], 'message.audit_status 标记命中敏感词'],
];

const rows = [];
let gaps = 0;
let warns = 0;
for (const [code, name, ts, note] of UC) {
  const missing = ts.filter((t) => !has(t));
  const uncovered = ts.length === 0;
  if (missing.length || uncovered) gaps++;
  if (note.startsWith('⚠')) warns++;
  rows.push({ code, name, ts, note, missing, uncovered });
}

const pad = (s, n) => {
  // 中文按 2 宽度近似
  let w = 0;
  for (const ch of s) w += /[\u4e00-\u9fff]/.test(ch) ? 2 : 1;
  return s + ' '.repeat(Math.max(0, n - w));
};

console.log('用例 → 表 覆盖核对（共 ' + UC.length + ' 条用例，' + tables.length + ' 张表）\n');
for (const r of rows) {
  const flag = r.uncovered ? '✗' : r.missing.length ? '✗' : '✓';
  console.log(` ${flag} ${pad(r.code, 9)} ${pad(r.name, 30)} ${r.ts.length ? r.ts.join(', ') : '（无表支撑）'}`);
  if (r.missing.length) console.log(`      ↳ 缺表：${r.missing.join(', ')}`);
  if (r.note) console.log(`      ↳ ${r.note}`);
}

// 基础字典表：被多处隐式引用（按科目筛选、统计、组卷），本身没有独立用例，
// ER 图里如果显示为"孤立实体"属于正常现象，不要删。
const SUPPORT_TABLES = ['subject'];

console.log(`\n未被用例直接引用的表：${tables.filter((t) => !UC.some((u) => u[2].includes(t))).join(', ') || '无'}`);
console.log(`  其中基础字典表（隐式引用，正常）：${SUPPORT_TABLES.filter((t) => tables.includes(t)).join(', ')}`);
console.log(`覆盖缺口：${gaps} 条用例，另有 ${warns} 处设计待确认`);
