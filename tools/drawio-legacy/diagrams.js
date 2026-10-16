/**
 * 四张用例图的图定义。
 * 运行：node tools/diagrams.js
 *
 * 版式约定（按实测值定的，别再凭感觉改小）：
 *   draw.io 渲染中文约 14px/字、英文约 7px/字（12px 字号）——比浏览器测量值更宽。
 *   因子中文字宽按 0.8em/字估算，行高 1.4em。
 */
const { writeDiagram } = require('./build-drawio');

/* ============================================================
 * 图0：模块 × 角色权限矩阵
 * ============================================================ */
const MODULES = [
  ['M1 账号与权限', ['✔', '✔', '✔', '✔']],
  ['M2 错题采集与识别', ['✔', '△', '△', '✔']],
  ['M3 错题本管理', ['✔', '△', '△', '—']],
  ['M4 题库', ['△', '✔', '—', '✔']],
  ['M5 做题与判分', ['✔', '△', '—', '—']],
  ['M6 学情诊断', ['✔', '✔', '△', '✔']],
  ['M7 个性化学习方案', ['✔', '△', '△', '—']],
  ['M8 班级与作业', ['△', '✔', '—', '✔']],
  ['M9 通讯与家校互动', ['✔', '✔', '✔', '✔']],
  ['M10 通知与消息中心', ['✔', '✔', '✔', '✔']],
];

function overviewPage() {
  const nodes = [
    { id: 'ov_lane', type: 'lane', label: '模块 × 角色权限矩阵（✔ 完整权限　△ 受限权限（只读 / 需授权）　— 无权限）', x: 40, y: 40, w: 940, h: 500, fill: '#FFFFFF', stroke: '#9CA3AF' },
    { id: 'ov_h0', type: 'text', x: 70, y: 84, w: 330, h: 30, label: '<b>功能模块</b>' },
    { id: 'ov_h1', type: 'text', x: 460, y: 84, w: 100, h: 30, label: '<b>学生</b>' },
    { id: 'ov_h2', type: 'text', x: 585, y: 84, w: 100, h: 30, label: '<b>教师</b>' },
    { id: 'ov_h3', type: 'text', x: 710, y: 84, w: 100, h: 30, label: '<b>家长</b>' },
    { id: 'ov_h4', type: 'text', x: 835, y: 84, w: 120, h: 30, label: '<b>管理员</b>' },
  ];
  MODULES.forEach((m, i) => {
    const y = 126 + i * 38;
    nodes.push({ id: 'ov_m' + i, type: 'text', x: 70, y, w: 370, h: 30, label: m[0] });
    m[1].forEach((v, j) => {
      const color = v === '✔' ? '#D5E8D4' : v === '△' ? '#FFE6CC' : '#F5F5F5';
      const stroke = v === '✔' ? '#82B366' : v === '△' ? '#D79B00' : '#B3B3B3';
      nodes.push({ id: `ov_c${i}_${j}`, type: 'box', x: 470 + j * 125, y, w: 105, h: 30, label: v, fill: color, stroke });
    });
  });
  nodes.push({
    id: 'ov_flow',
    type: 'note',
    x: 40, y: 570, w: 940, h: 170,
    label:
      '<b>三条贯穿全系统的业务主线（实验二顺序图从这里选）</b><br>' +
      '① 错题闭环：拍照 / 作答 → 识别入库 → 分类 → 弱项诊断 → 生成方案 → 推荐同类题 → 重做 → 掌握度回写<br>' +
      '② 教学闭环：教师看班级弱项 → 智能组卷 → 分层布置作业 → 学生作答 → 结果回流班级学情 → 教学调整<br>' +
      '③ 家校协同：数据产生 → 生成周报 / 教师反馈 → 推送家长 → 家长监督提醒 → 家校沟通 → 反哺方案执行率',
  });
  return { id: 'ov', name: '0-模块权限矩阵', w: 1020, h: 770, nodes, edges: [] };
}

/* ============================================================
 * 图1：总体用例图（修正版）
 *   注意：每个泳道只放用例椭圆，不再塞说明文字（真实字宽比估算宽，塞了必然溢出错位）。
 *   所有解释统一放到最底部的「修订说明 / 图例」两个框里。
 * ============================================================ */
function masterPage() {
  const N = (id, label, x, y, w = 260, h = 56) => ({ id, type: 'main', label, x, y, w, h });
  const nodes = [
    // 系统边界
    { id: 'sys', type: 'boundary', label: 'AI 智能错题整理与个性化学习方案生成系统', x: 90, y: 40, w: 2090, h: 1120 },

    // 三端泳道 + 公共 / 管理员泳道
    { id: 'laneS', type: 'lane', label: '学生端（Vue H5）', x: 110, y: 60, w: 600, h: 540, fill: '#F8FBFF', stroke: '#6C8EBF' },
    { id: 'laneT', type: 'lane', label: '教师端（Vue Web）', x: 730, y: 60, w: 600, h: 540, fill: '#F6FBF6', stroke: '#82B366' },
    { id: 'laneP', type: 'lane', label: '家长端（Vue H5）', x: 1350, y: 60, w: 600, h: 540, fill: '#FFFBF5', stroke: '#D79B00' },
    { id: 'laneC', type: 'lane', label: '公共模块（三端共用）', x: 110, y: 620, w: 1830, h: 300, fill: '#FCF8FF', stroke: '#9673A6' },
    { id: 'laneA', type: 'lane', label: '管理员 · 系统管理（P2，最后收尾）', x: 110, y: 950, w: 1830, h: 180, fill: '#F7F7F7', stroke: '#9CA3AF' },

    // 参与者
    { id: 'actS', type: 'actor', label: '学生', x: 30, y: 290, w: 40, h: 60 },
    { id: 'actT', type: 'actor', label: '教师', x: 645, y: 290, w: 40, h: 60 },
    { id: 'actP', type: 'actor', label: '家长', x: 1265, y: 290, w: 40, h: 60 },
    { id: 'actC', type: 'actor', label: '外部服务', x: 30, y: 730, w: 40, h: 60 },
    { id: 'actA', type: 'actor', label: '管理员', x: 1900, y: 1160, w: 40, h: 60 },

    // 学生端
    N('s1', '注册 / 登录', 180, 110),
    N('s2', '做题（刷题）', 180, 190),
    N('s3', '错题整理', 180, 270),
    N('s4', '弱项分析', 180, 350),
    N('s5', '个性化学习方案', 180, 430),
    N('s6', '作业 / AI 答疑', 180, 510),

    // 教师端
    N('t1', '注册 / 登录', 800, 110),
    N('t2', '班级管理', 800, 190),
    N('t3', '班级学情分析', 800, 270),
    N('t4', '学生个人学情', 800, 350),
    N('t5', '题库与上传', 800, 430),
    N('t6', '智能组卷 / 分层作业', 800, 510),

    // 家长端
    N('p1', '注册 / 登录', 1420, 110),
    N('p2', '绑定 / 解绑学生', 1420, 190),
    N('p3', '通知与学情互动', 1420, 270),
    N('p4', '学情监控与报告', 1420, 350),
    N('p5', '错题查看与打印', 1420, 430),
    N('p6', '学习方案监督', 1420, 510),

    // 公共模块（3 列布局，每列 3 行）
    { id: 'c1', type: 'service', label: '注册 / 登录 / 账号管理', x: 150, y: 660, w: 540, h: 50 },
    { id: 'c2', type: 'service', label: '题库（做题 / 组卷引用）', x: 150, y: 730, w: 540, h: 50 },
    { id: 'c3', type: 'service', label: '成绩查询与学情查询', x: 150, y: 800, w: 540, h: 50 },
    { id: 'c4', type: 'service', label: '通讯（私聊 / 群聊 / 社区）', x: 720, y: 660, w: 540, h: 50 },
    { id: 'c5', type: 'service', label: '消息中心与通知推送', x: 720, y: 730, w: 540, h: 50 },
    { id: 'c6', type: 'service', label: '设置与隐私（可见范围）', x: 720, y: 800, w: 540, h: 50 },
    { id: 'c7', type: 'service', label: 'AI 能力：OCR / 知识点标注 / 大模型答疑', x: 1290, y: 660, w: 630, h: 50 },
    { id: 'c8', type: 'service', label: '（预留接口 + 本地 Mock）', x: 1290, y: 730, w: 630, h: 50 },
    { id: 'c9', type: 'service', label: '短信验证码服务（外部）· 数据导出 / 打印（导出 PDF）', x: 1290, y: 800, w: 630, h: 50 },

    // 管理员端（单独一行铺开，避免和公共模块第 3 列撞位）
    { id: 'a1', type: 'service', label: '用户管理', x: 140, y: 1000, w: 320, h: 50 },
    { id: 'a2', type: 'service', label: '题目 / 题源审核', x: 500, y: 1000, w: 320, h: 50 },
    { id: 'a3', type: 'service', label: '知识点体系维护', x: 860, y: 1000, w: 320, h: 50 },
    { id: 'a4', type: 'service', label: '班级 / 学校归属维护', x: 1220, y: 1000, w: 320, h: 50 },
    { id: 'a5', type: 'service', label: '内容审核 / 公告', x: 1580, y: 1000, w: 320, h: 50 },

    // 修订说明 + 图例（放在系统边界下方，整行铺开，宽度充足不会溢出）
    { id: 'rev', type: 'text', x: 110, y: 1190, w: 2080, h: 230, label:
      '<b>本次修订说明（V1.1）</b><br>' +
      '1. 新增「拍照录题（AI 识别）」等核心用例，补上"错题从哪来"的闭环入口。<br>' +
      '2. 家长端删除「学习方案干预 → 调整学习计划」：方案所有权属于学生 + AI，家长仅查看 / 监督 / 提醒。<br>' +
      '3. 家长端「AI 讲解答疑」调整为只读「查看答疑记录」（AI 答疑的使用者为学生）。<br>' +
      '4. 绑定上限 3 位家长，不限父母关系；不提供教师 / 管理员代绑通道。<br>' +
      '5. 教师「题库」拆分为「班级专属题库」+「上传 / 审核题目」；第三方题源与管理员审核后置 P2。<br>' +
      '6. 补齐系统管理员参与者与系统边界。7. 用例编号规则：公共 UC-C、学生 UC-S、教师 UC-T、家长 UC-P、管理员 UC-A。<br>' +
      '<b>三端要点</b>　学生：拍照录题 · 错题重做与举一反三 · 错题本导出 · 执行打卡 · 我的作业 · AI 答疑 · 成长档案；<br>' +
      '　　教师：作业批改与讲评 · 家校沟通 · 教学数据导出 · 班级专属题库；家长：只读方案与答疑记录 · 监督提醒 · 最多绑定 3 个孩子。' },
    { id: 'lgd', type: 'legend', x: 110, y: 1440, w: 2080, h: 130, label:
      '<b>图例</b>：蓝色椭圆 = 主用例（Actor 直接发起）　紫框 = 公共模块 / 外部服务　灰底虚线框 = 系统边界<br>' +
      '<b>参与者</b>：学生、教师、家长（主参与者）；管理员（P2，仅保留边界与系统管理包）；短信 / OCR / 大模型（外部服务）<br>' +
      '<b>系统边界内</b>：账号权限、错题采集与识别、错题本、题库、做题判分、学情诊断、学习方案、班级作业、家校沟通、通知<br>' +
      '<b>系统边界外</b>：短信验证码、OCR 识别、大模型能力（预留接口 + 本地 Mock）、公共题源（P2）、打印（导出 PDF）<br>' +
      '<b>优先级</b>：P0 = 实验五~六冲刺必须交付；P1 = 冲刺后补齐；P2 = 实验八前收尾' },
  ];

  // 连线：
  //  - 参与者 → 各自泳道，用控制点走直角，避免斜线穿过别的泳道
  //  - 系统边界 → 公共模块 / 管理员，同样走直角到左侧空档
  //  - 主用例 → 公共模块用虚线 «use»
  //  - 不加"根节点→各用例"的放射线（12 条会缠成一团）
  const edges = [
    { id: 'e_s', from: 'actS', to: 'laneS', style: 'flow', points: [{ x: 60, y: 320 }, { x: 82, y: 320 }, { x: 82, y: 330 }] },
    { id: 'e_t', from: 'actT', to: 'laneT', style: 'flow', points: [{ x: 680, y: 320 }, { x: 702, y: 320 }, { x: 702, y: 330 }] },
    { id: 'e_p', from: 'actP', to: 'laneP', style: 'flow', points: [{ x: 1300, y: 320 }, { x: 1322, y: 320 }, { x: 1322, y: 330 }] },
    { id: 'e_c', from: 'actC', to: 'laneC', style: 'flow', points: [{ x: 60, y: 760 }, { x: 82, y: 760 }, { x: 82, y: 770 }] },
    { id: 'e_a', from: 'sys', to: 'laneA', style: 'flow', points: [{ x: 100, y: 900 }, { x: 100, y: 1040 }, { x: 105, y: 1040 }] },
    { id: 'e_i1', from: 's3', to: 'c2', style: 'use', label: '«use»' },
    { id: 'e_i2', from: 't5', to: 'c2', style: 'use', label: '«use»' },
    { id: 'e_i3', from: 's6', to: 'c7', style: 'use', label: '«use»' },
    { id: 'e_i4', from: 'p4', to: 'c3', style: 'use', label: '«use»' },
    { id: 'e_i5', from: 't6', to: 'c2', style: 'use', label: '«use»' },
    { id: 'e_i6', from: 's4', to: 'c3', style: 'use', label: '«use»' },
    { id: 'e_i7', from: 't3', to: 'c3', style: 'use', label: '«use»' },
    { id: 'e_i8', from: 'p3', to: 'c5', style: 'use', label: '«use»' },
  ];

  return { id: 'master', name: '1-总体用例图（修正版）', w: 2280, h: 1640, nodes, edges };
}

/* ============================================================
 * 图2~4：三端用例图（版式统一，实测字宽留足余量）
 * ============================================================ */
function endPage({ title, name, actor, legend, rows }) {
  const startY = 220;
  const rowH = 130;
  const boxH = Math.max(90, Math.ceil(rows.length * rowH * 0.72));
  const nodes = [
    { id: 'bd', type: 'boundary', label: name, x: 30, y: 40, w: 1360, h: startY + rows.length * rowH + 50 },
    { id: 'actor', type: 'actor', label: actor, x: 120, y: startY + (rows.length * rowH) / 2 - 30, w: 40, h: 60 },
    { id: 'root', type: 'main', label: name, x: 210, y: startY + (rows.length * rowH) / 2 - 30, w: 240, h: 60 },
    { id: 'lgd', type: 'legend', x: 700, y: 96, w: 660, h: 90, label: legend },
  ];
  const edges = [{ id: 'e_root', from: 'actor', to: 'root', style: 'assoc' }];
  rows.forEach((r, i) => {
    const y = startY + i * rowH;
    nodes.push({ id: r.id + '_m', type: 'main', label: `${r.label}\n[${r.prio}]`, x: 560, y, w: 320, h: 64 });
    const subH = Math.max(64, r.subs.length * 26);
    nodes.push({
      id: r.id + '_s', type: 'text', x: 960, y: y + 32 - subH / 2, w: 400, h: subH,
      label: r.subs.map((s) => '· ' + s).join('<br>'),
    });
    edges.push({ id: r.id + '_e', from: r.id + '_m', to: r.id + '_s', style: 'include', label: '«include»' });
    edges.push({ id: r.id + '_r', from: 'root', to: r.id + '_m', style: 'assoc' }); // 直角折线，避免斜线成扇形
  });
  return { id: name, name: title, w: 1420, h: startY + rows.length * rowH + 110, nodes, edges };
}

function studentPage() {
  const rows = [
    { id: 'su1', label: '注册 / 登录', subs: ['使用手机号', '获取验证码', '设置用户名和密码'], prio: 'P0' },
    { id: 'su2', label: '做题（刷题）', subs: ['按科目 / 知识点选题', '提交答案', '实时判分与查看解析'], prio: 'P0' },
    { id: 'su3', label: '拍照录题（AI 识别）', subs: ['拍照 / 选图上传', 'OCR 识别题干', '知识点自动标注', '识别结果人工修正'], prio: 'P0' },
    { id: 'su4', label: '错题整理', subs: ['收集错题进错题本', '按科目 / 题型 / 章节分类', '错因标签与删除', '重复错题合并'], prio: 'P0' },
    { id: 'su5', label: '弱项分析', subs: ['各科错题数量统计', '薄弱知识点识别（掌握度）', '生成弱项 TOP N 与建议'], prio: 'P0' },
    { id: 'su6', label: '个性化学习方案', subs: ['生成 / 查看学习计划', '方案任务拆解与每日推荐', '执行打卡与进度记录'], prio: 'P0' },
    { id: 'su7', label: '成绩查询', subs: ['成绩显示 / 分级', '鼓励评语', '历次成绩趋势'], prio: 'P1' },
    { id: 'su8', label: '错题重做与举一反三', subs: ['同类题 / 变式题推荐', '重做判分', '掌握度回写'], prio: 'P1' },
    { id: 'su9', label: '错题本查看与导出', subs: ['按分类 / 时间筛选', '导出 PDF', '打印'], prio: 'P1' },
    { id: 'su10', label: '我的作业', subs: ['查看待做作业', '提交作业', '查看批改结果'], prio: 'P1' },
    { id: 'su11', label: 'AI 讲解答疑', subs: ['对题目 / 知识点提问', '查看 AI 分步讲解'], prio: 'P1' },
    { id: 'su12', label: '加入班级', subs: ['输入班级邀请码', '等待教师确认'], prio: 'P1' },
  ];
  return endPage({
    title: '2-学生端用例图（修正版）', name: '学生端', actor: '学生',
    legend: '标注：P0 = 实验五~六冲刺必须交付；P1 = 冲刺后补齐；P2 = 实验八前收尾<br>虚线 «include» = 该用例包含的子功能；实线 = 参与者与用例的关联',
    rows,
  });
}

function teacherPage() {
  const rows = [
    { id: 'tu1', label: '注册 / 登录', subs: ['注册', '登录', '忘记密码'], prio: 'P0' },
    { id: 'tu2', label: '班级管理', subs: ['创建班级 / 生成邀请码', '查看成员', '移除成员'], prio: 'P0' },
    { id: 'tu3', label: '班级错题集合', subs: ['班级整体错题集合', '按学生 / 题目 / 时间筛选', '导出'], prio: 'P0' },
    { id: 'tu4', label: '班级学情分析', subs: ['班级薄弱知识点', '班级高频错题', '班级整体提升建议'], prio: 'P0' },
    { id: 'tu5', label: '学生个人学情', subs: ['学生个人错题集合', '学生个人薄弱知识点', '学生个人专项错题', '学生个人提升建议'], prio: 'P0' },
    { id: 'tu6', label: '智能组卷', subs: ['按知识点 / 难度 / 题量抽题', '手动换题', '试卷预览与保存'], prio: 'P0' },
    { id: 'tu7', label: '分层布置作业', subs: ['分层选择（基础 / 提升 / 挑战）', '设定截止时间', '发布并推送通知'], prio: 'P0' },
    { id: 'tu8', label: '班级专属题库', subs: ['班级整体题库', '教师自建班级题库'], prio: 'P1' },
    { id: 'tu9', label: '上传 / 审核题目', subs: ['手动录入 / 批量导入', '标注知识点与答案', '提交管理员审核（P2）'], prio: 'P1' },
    { id: 'tu10', label: '作业批改与讲评', subs: ['查看提交情况', '主观题批阅', '生成讲评清单'], prio: 'P1' },
    { id: 'tu11', label: '家校沟通', subs: ['发送学习反馈给家长', '接收家长消息'], prio: 'P1' },
    { id: 'tu12', label: '通讯', subs: ['群聊', '私聊', '社区'], prio: 'P2' },
    { id: 'tu13', label: '教学数据导出', subs: ['导出班级学情 Excel / PDF'], prio: 'P2' },
  ];
  return endPage({
    title: '3-教师端用例图（修正版）', name: '教师端', actor: '教师',
    legend: '标注：P0 = 实验五~六冲刺必须交付；P1 = 冲刺后补齐；P2 = 实验八前收尾<br>「题库」已拆分为班级专属题库 + 上传 / 审核题目',
    rows,
  });
}

function parentPage() {
  const rows = [
    { id: 'pu1', label: '注册 / 登录 / 忘记密码', subs: ['手机号注册', '登录', '验证码找回密码'], prio: 'P0' },
    { id: 'pu2', label: '绑定 / 解绑学生账号', subs: ['输入学生手机号 + 验证码', '发起绑定申请', '学生确认', '解绑（最多 3 位家长）'], prio: 'P0' },
    { id: 'pu3', label: '学情监控与报告', subs: ['查看孩子学情报告', '查看学情周报', '查看个性化学习方案（只读）'], prio: 'P0' },
    { id: 'pu4', label: '通知与学情互动', subs: ['查看教师反馈', '查看学习进度', '接收班级通知'], prio: 'P1' },
    { id: 'pu5', label: '学习方案监督', subs: ['查看学习计划与完成情况', '设置学习提醒', '向教师提建议'], prio: 'P1' },
    { id: 'pu6', label: '错题查看与打印', subs: ['查看错题本（按科目 / 时间）', '错题打印 / 导出'], prio: 'P1' },
    { id: 'pu7', label: '家校沟通', subs: ['与任课教师私聊', '接收教师反馈并回复'], prio: 'P1' },
    { id: 'pu8', label: '账户管理', subs: ['管理个人信息', '切换 / 管理多个孩子'], prio: 'P1' },
    { id: 'pu9', label: '查看答疑记录（只读）', subs: ['查看孩子 AI 答疑记录'], prio: 'P2' },
  ];
  return endPage({
    title: '4-家长端用例图（修正版）', name: '家长端', actor: '家长',
    legend: '修订：删除「调整学习计划」权限，家长仅查看 / 监督 / 提醒<br>「AI 讲解答疑」→ 只读的「查看答疑记录」；绑定上限 3 位家长',
    rows,
  });
}

writeDiagram('00-角色与模块权限矩阵.drawio', [overviewPage()]);
writeDiagram('01-总体用例图.drawio', [masterPage()]);
writeDiagram('02-学生端用例图.drawio', [studentPage()]);
writeDiagram('03-教师端用例图.drawio', [teacherPage()]);
writeDiagram('04-家长端用例图.drawio', [parentPage()]);
