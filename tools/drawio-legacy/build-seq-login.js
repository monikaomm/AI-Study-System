/**
 * 生成「注册 / 登录」顺序图（08-顺序图-注册登录.drawio）
 * 运行：node tools/build-seq-login.js
 *
 * 参数完全照抄参考实现（06-顺序图-拍照录题）：
 *   画布标题栏   shape=note，x=60 y=24，宽 = 画布宽-120，高 80
 *   生命线       shape=umlLifeline，宽 250，size=68（表头高），水平间距 310，起始 x=35，顶部 y=150
 *   消息行距     76；同步 endArrow=block;endFill=1；返回 endArrow=open;dashed=1;endSize=10
 *   消息线       edgeStyle=none + 绝对 sourcePoint/targetPoint（自动路由会被激活条带偏）
 *   激活条       14 宽，白底 #FFFFFF / #666666 描边
 *   消息标签     高 30，verticalAlign=bottom，位于箭头上方 34px
 *   业务便签     shape=note，宽 520，右侧留白区
 *   底部图例条   rounded=0 白底，横跨画布
 */
const fs = require('fs');
const path = require('path');

// 本文件位于 tools/drawio-legacy/，项目根目录要往上两级
const ROOT = path.join(__dirname, '..', '..');

// 生成产物写到 _script-generated/（归档区），加 regen- 前缀。
// 正式图采用团队人工精修版，放在 docs/diagrams/ 根目录，不允许被生成脚本覆盖。
const OUT =
  process.env.DRAWIO_OUT_LOGIN ||
  path.join(ROOT, 'docs', 'diagrams', '_script-generated', 'regen-08-顺序图-注册登录.drawio');

// ---------- 版式常量（与参考实现一致） ----------
const LIFE_W = 250;
const SPAN = 310;
const X0 = 35;
const TOP = 150;
const ROW = 76;
const FIRST = TOP + 150; // 第一条消息的 y
const BAR_W = 14;
const BAR_HALF = BAR_W / 2;
const NOTE_X = 2030;
const NOTE_W = 520;

const HELV = 'fontFamily=Helvetica;';
const S = {
  note: `shape=note;whiteSpace=wrap;html=1;size=16;fillColor=#FFF7E0;strokeColor=#D6B656;align=left;verticalAlign=top;spacingLeft=10;spacingTop=4;fontSize=12;${HELV}`,
  legend: `rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#CCCCCC;align=left;verticalAlign=top;spacingLeft=10;spacingTop=8;fontSize=12;${HELV}`,
  life: (fill, stroke) =>
    `shape=umlLifeline;perimeter=lifelinePerimeter;whiteSpace=wrap;html=1;container=0;collapsible=0;recursiveResize=0;outlineConnect=0;size=68;fillColor=${fill};strokeColor=${stroke};fontSize=12;fontStyle=0;verticalAlign=middle;${HELV}`,
  bar: `rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#666666;${HELV}`,
  msgLabel: `text;html=1;whiteSpace=wrap;align=center;verticalAlign=bottom;fontSize=12;strokeColor=none;fillColor=none;labelBackgroundColor=#FFFFFF;${HELV}`,
  stepLabel: `text;html=1;whiteSpace=wrap;align=left;verticalAlign=middle;fontSize=12;fontStyle=1;fontColor=#1F2937;strokeColor=none;fillColor=none;${HELV}`,
};
const SYNC = `html=1;rounded=0;endArrow=block;endFill=1;strokeColor=#374151;strokeWidth=1.4;edgeStyle=none;${HELV}`;
const RET = `html=1;rounded=0;endArrow=open;endSize=10;dashed=1;strokeColor=#6B7280;strokeWidth=1.2;edgeStyle=none;${HELV}`;

const esc = (s) =>
  String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/\r?\n/g, '&#10;');

// ---------- 参与者（lifeline 顶部表头文字） ----------
const PARTS = [
  { key: 'S', title: '学生', sub: 'Actor', fill: '#E8E8E8', stroke: '#666666' },
  { key: 'UI', title: '注册 / 登录界面', sub: '边界类 AuthUI', fill: '#DAE8FC', stroke: '#6C8EBF' },
  { key: 'C', title: '账号控制器', sub: '控制类 AccountController', fill: '#D5E8D4', stroke: '#82B366' },
  { key: 'SMS', title: '验证码服务', sub: '«interface» SmsService', fill: '#E1D5E7', stroke: '#9673A6' },
  { key: 'DB', title: '用户仓储', sub: '实体类 UserRepository', fill: '#FFE6CC', stroke: '#D79B00' },
  { key: 'JWT', title: '令牌服务', sub: '«interface» TokenService', fill: '#F8CECC', stroke: '#B85450' },
];

// ---------- 消息序列 ----------
// kind: send(同步实线) / ret(返回虚线) / self(自调用)
// step: 该行左侧的分区标签（仅首行给），sep: 该行前插入一条分区标题
const MSGS = [
  // ===== 注册流程 =====
  { kind: 'sep', text: '注册流程（UC-S-01）' },
  { from: 'S', to: 'UI', text: '1. 输入手机号，点击「获取验证码」' },
  { from: 'UI', to: 'C', text: '2. POST /auth/sms-code { phone }' },
  { from: 'C', to: 'C', kind: 'self', text: '2.1 校验手机号格式与唯一性', note: 0 },
  { from: 'C', to: 'SMS', text: '3. send(phone, code)' },
  { from: 'SMS', to: 'C', kind: 'ret', text: '3.1 下发成功（60s 内不可重发）' },
  { from: 'C', to: 'UI', kind: 'ret', text: '4. 返回发送结果与倒计时' },
  { from: 'UI', to: 'S', kind: 'ret', text: '5. 提示「验证码已发送」' },
  { from: 'S', to: 'UI', text: '6. 输入验证码 + 设置密码，提交注册' },
  { from: 'UI', to: 'C', text: '7. POST /auth/register { phone, code, password }' },
  { from: 'C', to: 'DB', text: '8. existsByPhone(phone)' },
  { from: 'DB', to: 'C', kind: 'ret', text: '8.1 false（未注册）' },
  { from: 'C', to: 'DB', text: '9. insert(user：密码 BCrypt 加盐哈希)' },
  { from: 'DB', to: 'C', kind: 'ret', text: '9.1 返回 userId', note: 1 },
  { from: 'C', to: 'UI', kind: 'ret', text: '10. 注册成功' },
  { from: 'UI', to: 'S', kind: 'ret', text: '11. 跳转登录页 / 自动登录' },
  // ===== 登录流程 =====
  { kind: 'sep', text: '登录流程（UC-C-02）' },
  { from: 'S', to: 'UI', text: '12. 输入手机号 + 密码（或验证码登录）' },
  { from: 'UI', to: 'C', text: '13. POST /auth/login { phone, password }' },
  { from: 'C', to: 'DB', text: '14. findByPhone(phone)' },
  { from: 'DB', to: 'C', kind: 'ret', text: '14.1 返回用户（密码哈希 + 状态）', note: 2 },
  { from: 'C', to: 'C', kind: 'self', text: '15. 比对密码哈希；累计失败次数', note: 3 },
  { from: 'C', to: 'JWT', text: '16. issue(userId, role)' },
  { from: 'JWT', to: 'C', kind: 'ret', text: '16.1 返回 JWT（含 userId / role）' },
  { from: 'C', to: 'DB', text: '17. 重置失败计数、更新最近登录时间' },
  { from: 'C', to: 'UI', kind: 'ret', text: '18. 返回 token + 角色信息' },
  { from: 'UI', to: 'S', kind: 'ret', text: '19. 按角色跳转：学生 / 家长 H5 首页，教师工作台' },
];

// ---------- 便签内容（按消息下标索引） ----------
const NOTES = {
  0: '<b>步骤 2 · 手机号校验</b><br>· 11 位、首位为 1、全数字，否则不发验证码<br>· 手机号已注册 → 提示「该手机号已注册，请直接登录」<br>· 同一手机号 60 秒内不可重复获取验证码',
  1: '<b>步骤 9 · 创建账号</b><br>· 密码 8~20 位且必须同时含字母与数字<br>· 密码只存 BCrypt 加盐哈希，禁止明文<br>· 学生注册后可先跳过年级 / 学校，首次做题前必须补全',
  2: '<b>步骤 14 · 异常流 E1　账号不存在</b><br>· 提示「手机号或密码错误」——<b>不区分</b>「账号不存在」与「密码错误」，防止账号枚举<br>· 账号被封禁 → 提示「账号已被禁用，请联系管理员」',
  3: '<b>步骤 15 · 登录风控</b><br>· 失败计数按「手机号 + IP」维度累计，连续失败 5 次锁定 15 分钟<br>· 登录成功即清零计数<br>· JWT 过期返回 401；用家长 token 调教师接口返回 403',
};

// ---------- 组装 ----------
const pageW = NOTE_X + NOTE_W + 70; // 生命线区 + 右侧便签留白区
const pageTitle = '<b>顺序图 3：UC-S-01 注册 / UC-C-02 登录</b>　三端共用的账号主线（学生 / 家长 / 教师同一套账号体系，仅角色不同）';

// 计算每条消息的 y
const rows = [];
let y = FIRST;
for (const m of MSGS) {
  if (m.kind === 'sep') {
    rows.push({ ...m, y: y - 38 });
    y += 16; // 分区标题占一点额外间距
    continue;
  }
  rows.push({ ...m, y });
  y += ROW;
}
const lastY = rows.filter((r) => r.kind !== 'sep').slice(-1)[0].y;
const lifeBottom = lastY + 170;
const lifeH = lifeBottom - TOP;
const pageH = lifeBottom + 150;

const LX = PARTS.map((_, i) => X0 + i * SPAN + LIFE_W / 2); // 生命线中心

const cells = [];
const push = (x) => cells.push(x);

// 标题栏
push(
  `<mxCell id="title" value="${esc(pageTitle)}" style="${S.note}" vertex="1" parent="1"><mxGeometry x="60" y="24" width="${pageW - 120}" height="80" as="geometry"/></mxCell>`
);

// 生命线
PARTS.forEach((p, i) => {
  const label = `<b>${p.title}</b><br><font style="font-size:11px">${p.sub}</font>`;
  push(
    `<mxCell id="L${i}" value="${esc(label)}" style="${S.life(p.fill, p.stroke)}" vertex="1" parent="1"><mxGeometry x="${X0 + i * SPAN}" y="${TOP}" width="${LIFE_W}" height="${lifeH}" as="geometry"/></mxCell>`
  );
});

// 激活条：把「连续发给同一对象」的区间合并成一条
const bars = [];
for (const r of rows) {
  if (r.kind === 'sep') continue;
  const targetKey = r.kind === 'self' ? r.from : r.to;
  const idx = PARTS.findIndex((p) => p.key === targetKey);
  const last = bars[bars.length - 1];
  if (last && last.idx === idx && r.y - last.bottom <= ROW) {
    last.bottom = r.y + 22;
  } else {
    bars.push({ idx, top: r.y - 22, bottom: r.y + 22 });
  }
}
bars.forEach((b, i) => {
  push(
    `<mxCell id="A${i}" value="" style="${S.bar}" vertex="1" parent="1"><mxGeometry x="${LX[b.idx] - BAR_HALF}" y="${b.top}" width="${BAR_W}" height="${Math.max(28, b.bottom - b.top)}" as="geometry"/></mxCell>`
  );
});

// 消息线与标签
let mi = 0;
const barTop = {}; // 记录每个参与者的激活条上下界，用于线端点落在条边缘
const barAt = (idx) => bars.find((b) => b.idx === idx);
for (const r of rows) {
  if (r.kind === 'sep') {
    push(
      `<mxCell id="step${mi}" value="${esc(`<b>${r.text}</b>`)}" style="${S.stepLabel}" vertex="1" parent="1"><mxGeometry x="${X0}" y="${r.y}" width="600" height="26" as="geometry"/></mxCell>`
    );
    continue;
  }
  const iFrom = PARTS.findIndex((p) => p.key === r.from);
  const iTo = PARTS.findIndex((p) => p.key === r.to);
  const style = r.kind === 'ret' ? RET : SYNC;
  const x1 = LX[iFrom];
  const x2 = LX[iTo];

  if (r.kind === 'self') {
    // 自调用：右侧折一个回环
    push(
      `<mxCell id="m${mi}" value="" style="${RET}" edge="1" parent="1"><mxGeometry relative="1" as="geometry">` +
        `<mxPoint x="${x1 + BAR_HALF}" y="${r.y}" as="sourcePoint"/><mxPoint x="${x1 + BAR_HALF}" y="${r.y + 34}" as="targetPoint"/>` +
        `<Array as="points"><mxPoint x="${x1 + 70}" y="${r.y}"/><mxPoint x="${x1 + 70}" y="${r.y + 34}"/></Array>` +
        `</mxGeometry></mxCell>`
    );
    push(
      `<mxCell id="m${mi}_t" value="${esc(r.text)}" style="${S.msgLabel}" vertex="1" parent="1"><mxGeometry x="${x1 - 350}" y="${r.y - 34}" width="340" height="30" as="geometry"/></mxCell>`
    );
  } else {
    const dir = Math.sign(iTo - iFrom);
    push(
      `<mxCell id="m${mi}" value="" style="${style}" edge="1" parent="1"><mxGeometry relative="1" as="geometry">` +
        `<mxPoint x="${x1 + dir * BAR_HALF}" y="${r.y}" as="sourcePoint"/><mxPoint x="${x2 - dir * BAR_HALF}" y="${r.y}" as="targetPoint"/>` +
        `</mxGeometry></mxCell>`
    );
    const w = Math.abs(x2 - x1) - 40;
    push(
      `<mxCell id="m${mi}_t" value="${esc(r.text)}" style="${S.msgLabel}" vertex="1" parent="1"><mxGeometry x="${Math.min(x1, x2) + 20}" y="${r.y - 34}" width="${w}" height="30" as="geometry"/></mxCell>`
    );
  }

  // 便签
  if (r.note != null && NOTES[r.note]) {
    const text = NOTES[r.note];
    const lines = text.split('<br>').length;
    const noteH = 26 + lines * 18;
    push(
      `<mxCell id="N${r.note}" value="${esc(text)}" style="${S.note}" vertex="1" parent="1"><mxGeometry x="${NOTE_X}" y="${r.y - 66}" width="${NOTE_W}" height="${noteH}" as="geometry"/></mxCell>`
    );
  }
  mi++;
}

// 图例条
push(
  `<mxCell id="lgd" value="${esc('<b>图例</b>　实线实心箭头 = 同步调用；虚线空心箭头 = 返回；白色窄条 = 激活期（该对象正在执行）；黄色便签 = 业务规则 / 异常流。<br><b>说明</b>　注册与登录共用同一套账号体系（<b>UC-C-01 / UC-C-02</b>），三端仅角色不同；验证码服务、令牌服务为外部能力，实验阶段先用 Mock 实现。')}" style="${S.legend}" vertex="1" parent="1"><mxGeometry x="60" y="${lifeBottom + 40}" width="${pageW - 120}" height="80" as="geometry"/></mxCell>`
);

const xml =
  '<mxfile host="app.diagrams.net" agent="software-engineering-team-zhi" version="24.0.0" type="device">' +
  `<diagram id="seq3" name="8-顺序图-注册登录">` +
  `<mxGraphModel dx="0" dy="0" grid="1" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" fold="1" page="1" pageScale="1" pageWidth="${pageW}" pageHeight="${pageH}" math="0" shadow="0">` +
  `<root><mxCell id="0"/><mxCell id="1" parent="0"/>${cells.join('')}</root>` +
  `</mxGraphModel></diagram></mxfile>`;

fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, xml, 'utf8');
console.log(`written ${path.basename(OUT)}  ${xml.length} bytes`);
console.log(`  画布 ${pageW}x${pageH}  生命线 ${PARTS.length} 条  消息 ${mi} 条  激活条 ${bars.length} 条  便签 ${Object.keys(NOTES).length} 个`);
