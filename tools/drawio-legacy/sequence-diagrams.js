/**
 * 类图 + 2 张顺序图（生成 .drawio）
 * 运行：node tools/sequence-diagrams.js
 *
 * 版式沿用参考实现（Claude 版）的参数：
 *   类框   = swimlane + childLayout=stackLayout，宽 340，行高 22，分隔线 8，标题栏 30
 *            → 容器高度 = 30 + 行数×22 (+8)，由 stackBox() 自动算，永不溢出
 *   顺序图 = shape=umlLifeline（宽 250，表头 size=68，间距 310）
 *            激活条 14 宽白底矩形；消息 edgeStyle=none 直线 + sourcePoint/targetPoint
 *            消息行距 76；标签 370 宽、高 30、贴在箭头上方 34px 处
 */
const { writeDiagram, stackBox } = require('./build-drawio');

/* ============================================================
 * 一、类图
 * ============================================================ */
const CLS = (name, attrs, methods, fill, stroke) => ({ name, attrs, methods, fill, stroke });
const BLUE = ['#DAE8FC', '#6C8EBF']; // 实体类
const ORANGE = ['#FFE6CC', '#D79B00']; // 错题相关核心实体
const GREEN = ['#D5E8D4', '#82B366']; // 关联类
const PURPLE = ['#E1D5E7', '#9673A6']; // AI 能力接口

const CLASSES = {
  User: CLS('User 用户', ['- id: Long', '- phone: String', '- passwordHash: String', '- role: Role', '- nickname: String', '- status: Int'], ['+ register()', '+ login()', '+ resetPassword()'], ...BLUE),
  StudentProfile: CLS('StudentProfile 学生档案', ['- userId: Long', '- grade: String', '- school: String', '- realName: String'], ['+ updateInfo()'], ...BLUE),
  FamilyBinding: CLS('FamilyBinding 家庭关系', ['- parentId: Long', '- studentId: Long', '- relation: String', '- status: BindStatus', '- boundAt: DateTime'], ['+ applyBind()', '+ confirm()', '+ unbind()'], ...GREEN),
  Clazz: CLS('Clazz 班级', ['- id: Long', '- name: String', '- grade: String', '- inviteCode: String', '- teacherId: Long'], ['+ create()', '+ resetCode()'], ...BLUE),
  ClassMember: CLS('ClassMember 班级成员', ['- clazzId: Long', '- studentId: Long', '- joinedAt: DateTime'], ['+ join()', '+ remove()'], ...GREEN),
  Notification: CLS('Notification 通知', ['- id: Long', '- receiverId: Long', '- type: String', '- content: String', '- readFlag: Boolean'], ['+ push()', '+ markRead()'], ...BLUE),
  Subject: CLS('Subject 科目', ['- id: Long', '- name: String'], [], ...BLUE),
  KnowledgePoint: CLS('KnowledgePoint 知识点', ['- id: Long', '- subjectId: Long', '- parentId: Long', '- name: String', '- level: Int'], ['+ children(): List', '+ masteryOf(studentId): Double'], ...BLUE),
  Question: CLS('Question 题目', ['- id: Long', '- subjectId: Long', '- type: QuestionType', '- difficulty: Int', '- stem: String', '- answer: String', '- analysis: String', '- source: QSource', '- auditStatus: Int'], ['+ add()', '+ batchImport()', '+ search()'], ...BLUE),
  QuestionKP: CLS('QuestionKP 题目-知识点 «关联类»', ['- questionId: Long', '- kpId: Long'], [], ...GREEN),
  Paper: CLS('Paper 试卷 / 作业', ['- id: Long', '- type: PaperType', '- title: String', '- clazzId: Long', '- layer: Layer', '- deadline: DateTime', '- status: Int'], ['+ assemble()', '+ publish()', '+ withdraw()'], ...BLUE),
  PaperQuestion: CLS('PaperQuestion 试卷-题目 «关联类»', ['- paperId: Long', '- questionId: Long', '- seq: Int', '- score: Int'], [], ...GREEN),
  AnswerRecord: CLS('AnswerRecord 作答记录', ['- id: Long', '- studentId: Long', '- paperId: Long', '- questionId: Long', '- answer: String', '- isCorrect: Boolean', '- score: Int', '- costMs: Int'], ['+ submit()', '+ judge()'], ...BLUE),
  WrongQuestion: CLS('WrongQuestion 错题', ['- id: Long', '- studentId: Long', '- questionId: Long', '- source: WSource', '- recognizeStatus: Int', '- wrongReason: String', '- firstAt: DateTime', '- mastery: Double', '- deletedAt: DateTime'], ['+ collect()', '+ classify()', '+ markMastered()', '+ merge()'], ...ORANGE),
  WrongCategory: CLS('WrongCategory 错题分类统计', ['- studentId: Long', '- subjectId: Long', '- type: QuestionType', '- chapter: String', '- cnt: Int'], ['+ recount()'], ...ORANGE),
  Report: CLS('Report 学情报告', ['- id: Long', '- ownerId: Long', '- type: ReportType', '- period: String', '- weakSnapshot: Json', '- generatedAt: DateTime'], ['+ generate()', '+ export()'], ...BLUE),
  StudyPlan: CLS('StudyPlan 学习方案', ['- id: Long', '- studentId: Long', '- period: String', '- goal: String', '- status: Int', '- createdAt: DateTime'], ['+ generate()', '+ adjust()', '+ finish()'], ...BLUE),
  PlanTask: CLS('PlanTask 方案任务', ['- id: Long', '- planId: Long', '- kpId: Long', '- questionCnt: Int', '- doneCnt: Int', '- planDate: Date', '- status: Int'], ['+ checkIn()'], ...BLUE),
  QaRecord: CLS('QaRecord 答疑记录', ['- id: Long', '- studentId: Long', '- questionId: Long', '- askText: String', '- aiAnswer: String', '- createdAt: DateTime'], ['+ ask()'], ...BLUE),
  Session: CLS('Session 会话', ['- id: Long', '- type: SessionType', '- memberIds: List'], ['+ create()'], ...BLUE),
  Message: CLS('Message 消息', ['- id: Long', '- sessionId: Long', '- senderId: Long', '- content: String', '- readFlag: Boolean'], ['+ send()'], ...BLUE),
  OcrService: CLS('«interface» OcrService', ['（AI 能力 · 预留接口 + Mock）'], ['+ recognize(image): OcrResult'], ...PURPLE),
  AiAnalysisService: CLS('«interface» AiAnalysisService', ['（AI 能力 · 预留接口 + Mock）'], ['+ tagKnowledge(stem): List', '+ generatePlan(weak): Object', '+ explain(q): String'], ...PURPLE),
};

/** 4 列布局：每列内依次往下堆，列宽 340 + 间距 80 */
const CLS_COLS = [
  ['User', 'StudentProfile', 'FamilyBinding', 'Clazz', 'ClassMember', 'Notification'],
  ['Subject', 'KnowledgePoint', 'Question', 'QuestionKP', 'Paper', 'PaperQuestion'],
  ['AnswerRecord', 'WrongQuestion', 'WrongCategory', 'Report'],
  ['StudyPlan', 'PlanTask', 'QaRecord', 'Session', 'Message', 'OcrService', 'AiAnalysisService'],
];

function classPage() {
  const COL_X = [60, 520, 980, 1440];
  const TOP = 210;
  const GAP = 24;
  const W = 340;
  const nodes = [
    { id: 'title', type: 'note', x: 60, y: 30, w: 1820, h: 100,
      label: '<b>类图 · AI 智能错题整理与个性化学习方案生成系统（实验二交付物）</b>　属性只列关键字段，getter / setter 省略；方法只列业务方法。<br>' +
        '<b>配色</b>　<font color="#3B5F9E">■</font> 实体类　<font color="#B07000">■</font> 错题相关核心实体（本系统差异化亮点）　<font color="#3B7A3B">■</font> 关联类（多对多拆表）　<font color="#7A4F96">■</font> AI 能力接口（预留 + Mock）　　<b>连线</b>　实线 = 关联（标注重数）；紫色虚线空心箭头 = «use» 依赖' },
  ];
  const contentBottom = { value: TOP };
  CLS_COLS.forEach((keys, ci) => {
    let y = TOP;
    keys.forEach((key) => {
      const spec = CLASSES[key];
      const box = stackBox({
        id: 'C_' + key, x: COL_X[ci], y, w: W, title: spec.name,
        fill: spec.fill, stroke: spec.stroke, attrs: spec.attrs, methods: spec.methods,
      });
      nodes.push(...box.nodes);
      y += box.height + GAP;
    });
    contentBottom.value = Math.max(contentBottom.value, y);
  });

  const E = (id, from, to, style, label, exit, entry) => ({ id, from, to, style, label, exit, entry });
  const edges = [
    E('r1', 'C_FamilyBinding', 'C_User', 'assoc', '家长 0..3 ＊— 1 学生', [0, 0.5], [1, 0.5]),
    E('r2', 'C_ClassMember', 'C_Clazz', 'assoc', '＊—1', [0, 0.5], [1, 0.5]),
    E('r3', 'C_Clazz', 'C_User', 'assoc', '班主任 1—1', [0, 0.42], [1, 0.42]),
    E('r4', 'C_QuestionKP', 'C_Question', 'assoc', '＊—1', [0, 0.5], [1, 0.5]),
    E('r5', 'C_QuestionKP', 'C_KnowledgePoint', 'assoc', '＊—1', [1, 0.5], [0, 0.5]),
    E('r6', 'C_Question', 'C_Subject', 'assoc', '＊—1', [0, 0.3], [1, 0.3]),
    E('r7', 'C_KnowledgePoint', 'C_Subject', 'assoc', '＊—1', [0, 0.5], [1, 0.5]),
    E('r8', 'C_PaperQuestion', 'C_Paper', 'assoc', '＊—1', [0, 0.5], [1, 0.5]),
    E('r9', 'C_PaperQuestion', 'C_Question', 'assoc', '＊—1', [1, 0.5], [0, 0.5]),
    E('r10', 'C_Paper', 'C_Clazz', 'assoc', '＊—1', [1, 0.5], [0, 0.5]),
    E('r11', 'C_AnswerRecord', 'C_User', 'assoc', '学生 1—＊', [0, 0.5], [1, 0.5]),
    E('r12', 'C_AnswerRecord', 'C_Paper', 'assoc', '＊—0..1', [0, 0.6], [1, 0.6]),
    E('r13', 'C_WrongQuestion', 'C_User', 'assoc', '学生 1—＊', [0, 0.5], [1, 0.5]),
    E('r14', 'C_WrongQuestion', 'C_Question', 'assoc', '＊—1', [0, 0.45], [1, 0.45]),
    E('r15', 'C_WrongCategory', 'C_User', 'assoc', '＊—1', [0, 0.6], [1, 0.6]),
    E('r16', 'C_Report', 'C_User', 'assoc', '个人 / 班级 1—＊', [0, 0.5], [1, 0.5]),
    E('r17', 'C_StudyPlan', 'C_User', 'assoc', '学生 1—＊', [0, 0.5], [1, 0.5]),
    E('r18', 'C_PlanTask', 'C_StudyPlan', 'compose', '＊—1 组合', [0, 0.4], [1, 0.4]),
    E('r19', 'C_PlanTask', 'C_KnowledgePoint', 'assoc', '＊—1', [0, 0.6], [1, 0.6]),
    E('r20', 'C_QaRecord', 'C_User', 'assoc', '学生 1—＊', [0, 0.5], [1, 0.5]),
    E('r21', 'C_Message', 'C_Session', 'compose', '＊—1 组合', [0, 0.5], [1, 0.5]),
    E('r22', 'C_Session', 'C_User', 'assoc', '成员 ＊—＊', [0, 0.4], [1, 0.4]),
    E('r23', 'C_Notification', 'C_User', 'assoc', '接收者 1—＊', [0, 0.5], [1, 0.5]),
    E('r24', 'C_StudentProfile', 'C_User', 'assoc', '1—1', [0, 0.3], [1, 0.3]),
    E('r25', 'C_WrongQuestion', 'C_OcrService', 'use', '拍照录题 «use»', [1, 0.3], [0, 0.5]),
    E('r26', 'C_WrongCategory', 'C_AiAnalysisService', 'use', '标注 / 诊断 «use»', [1, 0.4], [0, 0.35]),
    E('r27', 'C_StudyPlan', 'C_AiAnalysisService', 'use', '生成方案 «use»', [1, 0.7], [0, 0.65]),
    E('r28', 'C_QaRecord', 'C_AiAnalysisService', 'use', '答疑 «use»', [1, 0.5], [0, 0.85]),
  ];

  nodes.push({
    id: 'foot', type: 'legend', x: 60, y: contentBottom.value + 20, w: 1820, h: 190,
    label: '<b>与用例 / 实验的对接</b><br>' +
      '· 本图的每个实体都对应 <b>02-决策记录与后端选型.md</b> 第三节的一张表（共 20 张），实验三建表 SQL 直接由本图推导。<br>' +
      '· 边界类 / 控制类（如 WrongQuestionUI、WrongQuestionController）见 <b>06 / 07 顺序图</b>，静态结构在本图只保留实体类与 AI 接口。<br>' +
      '· 实验五~六冲刺实现顺序建议：User / StudentProfile / ClassMember → Question / KnowledgePoint → WrongQuestion / WrongCategory → StudyPlan / PlanTask。<br>' +
      '· QuestionKP、PaperQuestion 是为多对多关系拆出的关联类，建表时不要漏掉。',
  });

  return { id: 'cls', name: '5-类图（实验二交付物）', w: 1880, h: contentBottom.value + 250, nodes, edges };
}

/* ============================================================
 * 二、顺序图（参考实现参数：lifeline 250 宽 / 间距 310 / 行距 76 / 激活条 14）
 * ============================================================ */
function sequencePage({ id, name, title, participants, messages }) {
  const SPAN = 310;
  const LIFE_W = 250;
  const LIFE_X0 = 35;
  const TOP = 150;
  const ROW = 76;
  const firstY = TOP + 150;
  const LX = participants.map((_, i) => LIFE_X0 + i * SPAN + LIFE_W / 2); // 生命线中心
  const lastY = firstY + (messages.length - 1) * ROW;
  const LIFE_BOTTOM = lastY + 170;
  const LIFE_H = LIFE_BOTTOM - TOP;
  const pageW = LIFE_X0 + participants.length * SPAN + 40;

  const nodes = [
    { id: 'title', type: 'note', x: 60, y: 24, w: pageW - 120, h: 84, label: title },
  ];
  const FILLS = [
    ['#E8E8E8', '#666666'],
    ['#DAE8FC', '#6C8EBF'],
    ['#D5E8D4', '#82B366'],
    ['#E1D5E7', '#9673A6'],
    ['#FFE6CC', '#D79B00'],
    ['#F8CECC', '#B85450'],
  ];
  participants.forEach((p, i) => {
    const [f, s] = FILLS[i % FILLS.length];
    nodes.push({
      id: 'L' + i, type: 'lifeline', x: LIFE_X0 + i * SPAN, y: TOP, w: LIFE_W, h: LIFE_H,
      fill: f, stroke: s,
      label: `<b>${p.label}</b><br><font style="font-size:11px">${p.text}</font>`,
    });
  });

  // 激活条：连续发给同一对象的区间合并成一条（简化：按"相邻同目标"分组）
  const bars = [];
  messages.forEach((m, i) => {
    const idx = m.style === 'self' ? participants.findIndex((p) => p.id === m.from) : participants.findIndex((p) => p.id === m.to);
    const y = firstY + i * ROW;
    const last = bars[bars.length - 1];
    if (last && last.idx === idx && last.bottom >= y - 2) {
      last.bottom = y + ROW - 24;
    } else {
      bars.push({ idx, top: y - 20, bottom: y + ROW - 24 });
    }
  });
  bars.forEach((b, i) => {
    nodes.push({
      id: 'A' + i, type: 'activation', x: LX[b.idx] - 7, y: b.top, w: 14, h: Math.max(28, b.bottom - b.top),
    });
  });

  const edges = [];
  messages.forEach((m, i) => {
    const y = firstY + i * ROW;
    const iFrom = participants.findIndex((p) => p.id === m.from);
    const iTo = participants.findIndex((p) => p.id === m.to);
    const isSelf = m.style === 'self';
    const isRet = m.style === 'ret';
    const half = 7; // 激活条半宽
    if (isSelf) {
      const x = LX[iFrom];
      edges.push({
        id: 'm' + i, style: isRet ? 'ret' : 'msg',
        from: x + half, fromY: y, to: x + half, toY: y + 34,
        points: [{ x: x + 70, y }, { x: x + 70, y: 34 + y }],
      });
      // 自调用标签放在回环左侧，宽度足够放下长标签
      nodes.push({
        id: 'm' + i + '_t', type: 'msgLabel', x: x - 270, y: y - 34, w: 250, h: 30, label: m.label,
      });
    } else {
      const dir = Math.sign(iTo - iFrom);
      edges.push({
        id: 'm' + i, style: isRet ? 'ret' : 'msg',
        from: LX[iFrom] + dir * half, fromY: y, to: LX[iTo] - dir * half, toY: y,
      });
      const x1 = LX[iFrom];
      const x2 = LX[iTo];
      const w = Math.abs(x2 - x1) - 40;
      nodes.push({
        id: 'm' + i + '_t', type: 'msgLabel',
        x: Math.min(x1, x2) + 20, y: y - 34, w, h: 30, label: m.label,
      });
    }
    if (m.note) {
      const noteX = pageW - 20;
      void noteX;
    }
  });

  return { id, name, w: pageW, h: LIFE_BOTTOM + 120, nodes, edges };
}

/* --- 顺序图 1：拍照录题（错题闭环主线） --- */
function seq1() {
  const P = [
    { id: 'S', label: '学生', text: 'Actor' },
    { id: 'UI', label: '录题界面', text: '边界类 WrongQuestionUI' },
    { id: 'C', label: '错题控制器', text: '控制类 WrongQuestionController' },
    { id: 'OCR', label: '识别服务', text: '«interface» OcrService' },
    { id: 'AI', label: 'AI 分析服务', text: '«interface» AiAnalysisService' },
    { id: 'DB', label: '错题仓储', text: '实体类 WrongQuestionRepository' },
  ];
  const M = [
    { from: 'S', to: 'UI', label: '1. 拍照 / 从相册选图' },
    { from: 'UI', to: 'C', label: '2. POST /wrong-questions/ocr（压缩后图片）' },
    { from: 'C', to: 'OCR', label: '3. recognize(image)' },
    { from: 'OCR', to: 'C', style: 'ret', label: '3.1 返回题干文本 + 置信度' },
    { from: 'C', to: 'AI', label: '4. tagKnowledge(stem)' },
    { from: 'AI', to: 'C', style: 'ret', label: '4.1 返回候选知识点' },
    { from: 'C', to: 'DB', label: '5. saveDraft(识别结果)' },
    { from: 'DB', to: 'C', style: 'ret', label: '5.1 返回草稿 id' },
    { from: 'C', to: 'UI', style: 'ret', label: '6. 返回识别结果 + 草稿 id' },
    { from: 'UI', to: 'S', style: 'ret', label: '7. 展示识别结果，允许编辑' },
    { from: 'S', to: 'UI', label: '8. 修改题干 / 改知识点 / 填答案' },
    { from: 'UI', to: 'C', label: '9. POST /wrong-questions/confirm' },
    { from: 'C', to: 'DB', label: '10. confirm(draftId, 修正内容)' },
    { from: 'DB', to: 'C', style: 'ret', label: '10.1 返回错题 id，status = 已确认' },
    { from: 'C', to: 'AI', style: 'self', label: '11. 异步：重算掌握度' },
    { from: 'C', to: 'UI', style: 'ret', label: '12. 返回成功（错题 id）' },
    { from: 'UI', to: 'S', style: 'ret', label: '13. 提示「已加入错题本」' },
    { from: 'C', to: 'AI', style: 'self', label: '14. [异常] OCR 超时 → 降级手动录入' },
  ];
  return sequencePage({
    id: 'seq1', name: '6-顺序图-UC-S-05 拍照录题',
    title: '<b>顺序图 1：UC-S-05 拍照录题（AI 识别）</b>　错题闭环主线的入口<br>' +
      '<font style="font-size:11px">前置：已登录且已授权相机 / 相册；校验：单张图片 ≤ 10MB、张数 ≤ 9、格式 jpg / png / webp；识别结果未经学生确认不写入错题本；' +
      '异常流 E2：OCR 超时或不可用 → 提示「识别服务繁忙」，降级为手动录入，任务进重试队列（≤ 3 次）</font>',
    participants: P, messages: M,
  });
}

/* --- 顺序图 2：智能组卷与分层布置作业（教学闭环主线） --- */
function seq2() {
  const P = [
    { id: 'T', label: '教师', text: 'Actor' },
    { id: 'UI', label: '组卷界面', text: '边界类 PaperUI' },
    { id: 'C', label: '组卷控制器', text: '控制类 PaperController' },
    { id: 'R', label: '学情服务', text: '控制类 ReportService' },
    { id: 'B', label: '题库服务', text: '控制类 QuestionBankService' },
    { id: 'DB', label: '试卷仓储', text: '实体类 PaperRepository' },
  ];
  const M = [
    { from: 'T', to: 'UI', label: '1. 选择班级，点击「智能组卷」' },
    { from: 'UI', to: 'C', label: '2. GET /papers/weak-points?clazzId=' },
    { from: 'C', to: 'R', label: '3. weakPointsOf(clazzId, period)' },
    { from: 'R', to: 'C', style: 'ret', label: '3.1 返回班级薄弱知识点 TOP N' },
    { from: 'C', to: 'UI', style: 'ret', label: '4. 展示弱项，供教师勾选' },
    { from: 'T', to: 'UI', label: '5. 勾选知识点 + 设置题量 / 难度分布' },
    { from: 'UI', to: 'C', label: '6. POST /papers/assemble（题量 1~50）' },
    { from: 'C', to: 'B', label: '7. pick(知识点, 难度, 题量)' },
    { from: 'B', to: 'B', style: 'self', label: '7.1 先班级题库，不足补公共题源' },
    { from: 'B', to: 'C', style: 'ret', label: '7.2 返回题目列表（含缺口数）' },
    { from: 'C', to: 'DB', label: '8. saveDraft(paper)' },
    { from: 'DB', to: 'C', style: 'ret', label: '8.1 返回试卷草稿 id' },
    { from: 'C', to: 'UI', style: 'ret', label: '9. 返回试卷预览（可逐题换题）' },
    { from: 'T', to: 'UI', label: '10. 分层（基础 / 提升 / 挑战）+ 截止时间' },
    { from: 'UI', to: 'C', label: '11. POST /papers/{id}/publish' },
    { from: 'C', to: 'DB', label: '12. publish(paperId, 分层, deadline)' },
    { from: 'DB', to: 'C', style: 'ret', label: '12.1 返回发布结果' },
    { from: 'C', to: 'UI', style: 'self', label: '13. 异步：推送通知给学生与家长' },
    { from: 'C', to: 'UI', style: 'ret', label: '14. 返回「发布成功」' },
    { from: 'UI', to: 'T', style: 'ret', label: '15. 展示发布结果与提交进度入口' },
  ];
  return sequencePage({
    id: 'seq2', name: '7-顺序图-UC-T-06/07 智能组卷',
    title: '<b>顺序图 2：UC-T-06 智能组卷 + UC-T-07 分层布置作业</b>　教学闭环主线的核心<br>' +
      '<font style="font-size:11px">校验：题量 1~50、难度分布合计 = 100%、班级必须有学生、截止时间须晚于当前时间；发布后题目不可改（需撤回重发）；' +
      '异常流 E1：题目不足 → 返回缺口数量，并给出降低难度 / 减少题量 / 跨知识点补充三种降级选项</font>',
    participants: P, messages: M,
  });
}

writeDiagram('05-类图.drawio', [classPage()]);
writeDiagram('06-顺序图-拍照录题.drawio', [seq1()]);
writeDiagram('07-顺序图-智能组卷.drawio', [seq2()]);

