/**
 * drawio 生成器：把 JS 里声明的图编译成 .drawio 文件。
 * 用法：node tools/build-drawio.js（被 diagrams.js / sequence-diagrams.js 引用）
 *
 * ============ 布局铁律（从参考实现学到的，别再犯） ============
 * 1) draw.io 渲染中文约 14px/字（12px 字号）、行高约 22px，比浏览器测量值更宽。
 *    形状尺寸中文字宽按 0.8em 估并留 15% 余量；宁可大不可小。
 * 2) **多行内容一律用「容器 + 子文本行」**（swimlane + childLayout=stackLayout + 每行一个 text 子元素），
 *    绝不要把多行 HTML 塞进固定高度的单个标签 —— 那必然溢出（文字跑到方框外）。
 * 3) value 里不能出现裸 `<`（XML 非法），一律走 labelToValue()。
 * 4) mxGraphModel 的 dx/dy 是打开时的滚动位置，必须为 0。
 * 5) 顺序图的消息线必须 edgeStyle=none（直线）+ 显式 sourcePoint/targetPoint，
 *    用 draw.io 的自动路由会被激活条干扰而绕道。
 */

const fs = require('fs');
const path = require('path');

// 本文件位于 tools/drawio-legacy/，项目根目录要往上两级
const ROOT = path.join(__dirname, '..', '..');

// 生成产物一律写到 _script-generated/（归档区）。
// 正式图采用团队人工精修版，放在 docs/diagrams/ 根目录，**不允许**被生成脚本覆盖。
// 需要临时改输出位置时设置环境变量 DRAWIO_OUT。
const OUT =
  process.env.DRAWIO_OUT || path.join(ROOT, 'docs', 'diagrams', '_script-generated');

// 生成文件统一加 regen- 前缀，避免与正式图同名
const PREFIX = process.env.DRAWIO_PREFIX || 'regen-';

// ---------- 主题 / 样式 ----------
const HELV = 'fontFamily=Helvetica;';
const S = {
  actor: `shape=umlActor;verticalLabelPosition=bottom;verticalAlign=top;html=1;outlineConnect=0;fontSize=12;${HELV}`,

  /** 泳道容器（标题栏在顶部） */
  lane: (fill, stroke) =>
    `swimlane;html=1;startSize=34;horizontal=1;fillColor=${fill};strokeColor=${stroke};fontColor=#1F2937;fontStyle=1;fontSize=13;rounded=1;arcSize=6;collapsible=0;recursiveResize=0;${HELV}`,

  /** 系统边界 */
  boundary:
    'rounded=0;html=1;dashed=1;dashPattern=8 4;fillColor=none;strokeColor=#9CA3AF;verticalAlign=top;fontStyle=1;fontSize=13;fontColor=#6B7280;' +
    HELV,

  /** 用例椭圆：宽而扁，标题与编号一行放得下 */
  usecase: (fill, stroke) =>
    `ellipse;whiteSpace=wrap;html=1;fillColor=${fill};strokeColor=${stroke};fontSize=12;align=center;verticalAlign=middle;${HELV}`,

  main: `ellipse;whiteSpace=wrap;html=1;fillColor=#DAE8FC;strokeColor=#6C8EBF;fontStyle=1;fontSize=13;${HELV}`,
  sub: `ellipse;whiteSpace=wrap;html=1;fillColor=#F5F5F5;strokeColor=#9E9E9E;fontSize=12;${HELV}`,

  note:
    'shape=note;whiteSpace=wrap;html=1;size=16;fillColor=#FFF7E0;strokeColor=#D6B656;align=left;verticalAlign=top;spacingLeft=10;spacingTop=4;fontSize=12;' +
    HELV,
  legend:
    'rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#D0D0D0;align=left;verticalAlign=top;spacingLeft=10;spacingTop=6;fontSize=12;' +
    HELV,
  text: `text;html=1;whiteSpace=wrap;align=left;verticalAlign=middle;fontSize=12;strokeColor=none;fillColor=none;spacingLeft=4;${HELV}`,
  service: `rounded=1;arcSize=12;whiteSpace=wrap;html=1;fillColor=#E1D5E7;strokeColor=#9673A6;fontSize=12;${HELV}`,
  box: (fill, stroke) => `rounded=1;arcSize=6;whiteSpace=wrap;html=1;fillColor=${fill};strokeColor=${stroke};fontSize=12;${HELV}`,

  /**
   * 类框 / 行式容器：swimlane + 竖向堆叠，子元素从 startSize 处依次往下排。
   * 容器高度必须 = startSize + Σ子元素高度，否则内容会被裁掉或留白。
   */
  stack: (fill, stroke) =>
    `swimlane;html=1;childLayout=stackLayout;horizontal=1;startSize=30;horizontalStack=0;resizeParent=0;resizeParentMax=0;resizeLast=0;collapsible=0;marginBottom=0;whiteSpace=wrap;fillColor=${fill};strokeColor=${stroke};fontStyle=1;fontSize=13;align=center;verticalAlign=middle;${HELV}`,
  stackRow: `text;html=1;strokeColor=none;fillColor=none;align=left;verticalAlign=middle;spacingLeft=10;spacingRight=6;overflow=hidden;rotatable=0;fontSize=12;${HELV}`,
  stackDiv: (stroke) =>
    `line;strokeWidth=1;fillColor=none;align=left;verticalAlign=middle;spacingTop=-1;spacingLeft=3;spacingRight=3;rotatable=0;labelPosition=right;points=[];strokeColor=${stroke};${HELV}`,

  /** 顺序图生命线（draw.io 自带形状，虚线段由 size 控制表头高度） */
  lifeline: (fill, stroke) =>
    `shape=umlLifeline;perimeter=lifelinePerimeter;whiteSpace=wrap;html=1;container=0;collapsible=0;recursiveResize=0;outlineConnect=0;size=68;fillColor=${fill};strokeColor=${stroke};fontSize=12;fontStyle=0;verticalAlign=middle;${HELV}`,
  /** 激活条 */
  activation: 'rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#666666;' + HELV,
  /** 顺序图消息标签 */
  msgLabel:
    'text;html=1;whiteSpace=wrap;align=center;verticalAlign=bottom;fontSize=12;strokeColor=none;fillColor=none;labelBackgroundColor=#FFFFFF;' +
    HELV,
};

const KINDS = {
  actor: (n) => ({ style: S.actor, w: 48, h: 64, label: n.label }),
  main: (n) => ({ style: S.main, w: 200, h: 56, label: n.label }),
  sub: (n) => ({ style: S.sub, w: 190, h: 44, label: n.label }),
  usecase: (n) => ({ style: S.usecase(n.fill || '#DAE8FC', n.stroke || '#6C8EBF'), w: n.w || 530, h: n.h || 46, label: n.label }),
  box: (n) => ({ style: S.box(n.fill || '#FFF2CC', n.stroke || '#D6B656'), w: n.w || 170, h: n.h || 40, label: n.label }),
  lane: (n) => ({ style: S.lane(n.fill || '#F8F9FA', n.stroke || '#9CA3AF'), w: n.w, h: n.h, label: n.label }),
  boundary: (n) => ({ style: S.boundary, w: n.w, h: n.h, label: n.label }),
  note: (n) => ({ style: S.note, w: n.w || 300, h: n.h || 120, label: n.label }),
  text: (n) => ({ style: S.text, w: n.w || 300, h: n.h || 120, label: n.label }),
  legend: (n) => ({ style: S.legend, w: n.w || 300, h: n.h || 120, label: n.label }),
  service: (n) => ({ style: S.service, w: n.w || 150, h: n.h || 46, label: n.label }),
  stack: (n) => ({ style: S.stack(n.fill || '#DAE8FC', n.stroke || '#6C8EBF'), w: n.w || 340, h: n.h || 74, label: n.label }),
  stackRow: (n) => ({ style: S.stackRow, w: n.w || 340, h: 22, label: n.label }),
  stackDiv: (n) => ({ style: S.stackDiv(n.stroke || '#6C8EBF'), w: n.w || 340, h: 8, label: '' }),
  lifeline: (n) => ({ style: S.lifeline(n.fill || '#E8E8E8', n.stroke || '#666666'), w: n.w || 250, h: n.h || 600, label: n.label }),
  activation: (n) => ({ style: S.activation, w: 14, h: n.h || 80, label: '' }),
  msgLabel: (n) => ({ style: S.msgLabel, w: n.w || 370, h: 30, label: n.label }),
};

const EDGES = {
  plain: 'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=none;strokeColor=#374151;' + HELV,
  include:
    'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=open;dashed=1;strokeColor=#6B7280;fontSize=11;fontColor=#4B5563;' + HELV,
  use: 'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=block;endFill=0;dashed=1;strokeColor=#9673A6;fontSize=11;fontColor=#6B21A8;' + HELV,
  flow: 'edgeStyle=orthogonalEdgeStyle;rounded=1;html=1;endArrow=block;strokeColor=#374151;fontSize=11;' + HELV,
  inherit: 'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=block;endFill=0;strokeColor=#374151;fontSize=11;' + HELV,
  compose:
    'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=block;endFill=1;startArrow=diamondThin;startFill=1;strokeColor=#374151;fontSize=11;' + HELV,
  assoc: 'edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;endArrow=none;strokeColor=#374151;strokeWidth=1.2;' + HELV,
  /** 顺序图消息：edgeStyle=none 才是真直线，自动路由会被激活条带偏 */
  msg: 'html=1;rounded=0;endArrow=block;endFill=1;strokeColor=#374151;strokeWidth=1.4;edgeStyle=none;' + HELV,
  ret: 'html=1;rounded=0;endArrow=open;endSize=10;dashed=1;strokeColor=#6B7280;strokeWidth=1.2;edgeStyle=none;' + HELV,
  noteEdge: 'html=1;endArrow=none;dashed=1;dashPattern=2 2;strokeColor=#D6B656;edgeStyle=none;' + HELV,
};

const esc = (s) =>
  String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/\r?\n/g, '&#10;');

/**
 * 显示文字：调用方可直接写 <b> <br> <font>；这里做白名单清洗 + 实体转义，
 * 保证属性值里永远不出现裸 `<`（否则 XML 非法，draw.io 会丢内容）。
 */
const ALLOWED_TAGS = /^(b|i|u|em|strong|br|hr|font|span|sub|sup|div|p|small|code|table|tr|td|li|ul|ol)$/i;

function labelToValue(s) {
  return sanitizeHtmlLabel(String(s == null ? '' : s));
}

function sanitizeHtmlLabel(html) {
  const src = String(html == null ? '' : html).replace(/\r?\n/g, '<br>');
  let out = '';
  let i = 0;
  while (i < src.length) {
    const c = src[i];
    if (c === '<') {
      const close = src.indexOf('>', i);
      const inner = close === -1 ? null : src.slice(i + 1, close);
      const name = inner === null ? null : (/^\/?\s*([a-zA-Z][a-zA-Z0-9]*)/.exec(inner) || [])[1];
      if (name && ALLOWED_TAGS.test(name)) {
        const isClose = /^\/\s*/.test(inner) || /\/$/.test(inner.trim());
        out += '&lt;' + (isClose ? '/' : '') + name.toLowerCase() + '&gt;';
        i = close + 1;
      } else {
        out += '&lt;';
        i += 1;
      }
    } else if (c === '&') {
      const ent = /^&(#[0-9]+|#x[0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);/.exec(src.slice(i));
      if (ent) {
        out += '&amp;' + ent[0].slice(1);
        i += ent[0].length;
      } else {
        out += '&amp;';
        i += 1;
      }
    } else if (c === '>') {
      out += '&gt;';
      i += 1;
    } else if (c === '"') {
      out += '&quot;';
      i += 1;
    } else {
      out += c;
      i += 1;
    }
  }
  return out;
}

/** 生成脚本自检：属性值里不允许出现裸 < > 或换行（XML 合法性的硬指标） */
function assertValidValue(v, where) {
  const stripped = String(v).replace(/&(?:lt|gt|amp|quot|apos|#\d+|#x[0-9a-fA-F]+);/g, '');
  if (/[<>\n\r]/.test(stripped)) {
    throw new Error('属性值含非法裸字符（会让 draw.io 解析失败）: ' + where + ' = ' + JSON.stringify(v));
  }
  return v;
}

function buildPage(page) {
  const cells = ['<mxCell id="0"/>', '<mxCell id="1" parent="0"/>'];
  for (const n of page.nodes || []) {
    const k = KINDS[n.type];
    if (!k) throw new Error('unknown node type: ' + n.type);
    const spec = k(n);
    const w = n.w != null ? n.w : spec.w;
    const h = n.h != null ? n.h : spec.h;
    // 子元素几何相对父容器；stackLayout 时 x 留空、y 由生成器算好
    const xmlAttr = n.xAttr === undefined ? `x="${n.x == null ? 0 : n.x}"` : n.xAttr;
    const geo = `<mxGeometry ${xmlAttr} y="${n.y}" width="${w}" height="${h}" as="geometry"/>`;
    cells.push(
      `<mxCell id="${n.id}" value="${labelToValue(spec.label)}" style="${spec.style}" vertex="1" parent="${n.parent || '1'}">${geo}</mxCell>`
    );
  }
  for (const e of page.edges || []) {
    const style = e.style ? EDGES[e.style] || e.style : '';
    const pts = (e.points || []).map((p) => `<mxPoint x="${p.x}" y="${p.y}"/>`).join('');
    const free = e.fromY != null && e.toY != null; // 顺序图消息线
    const geoInner = free
      ? `<mxPoint x="${e.from}" y="${e.fromY}" as="sourcePoint"/><mxPoint x="${e.to}" y="${e.toY}" as="targetPoint"/>${pts ? `<Array as="points">${pts}</Array>` : ''}`
      : pts
      ? `<Array as="points">${pts}</Array>`
      : '';
    const geo = `<mxGeometry relative="1" as="geometry">${geoInner}</mxGeometry>`;
    const ends = free ? '' : ` source="${e.from}" target="${e.to}"`;
    const exitEntry = e.exit ? `exitX=${e.exit[0]};exitY=${e.exit[1]};exitDx=0;exitDy=0;` : '';
    const entryEntry = e.entry ? `entryX=${e.entry[0]};entryY=${e.entry[1]};entryDx=0;entryDy=0;` : '';
    cells.push(
      `<mxCell id="${e.id}" value="" style="${style}${exitEntry}${entryEntry}" edge="1" parent="1"${ends}>${geo}</mxCell>`
    );
  }
  return (
    `<diagram id="${page.id}" name="${esc(page.name)}">` +
    `<mxGraphModel dx="0" dy="0" grid="0" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" fold="1" page="1" pageScale="1" pageWidth="${page.w || 1400}" pageHeight="${page.h || 1200}" math="0" shadow="0">` +
    `<root>${cells.join('')}</root></mxGraphModel></diagram>`
  );
}

function writeDiagram(file, pages) {
  const xml =
    '<mxfile host="app.diagrams.net" agent="software-engineering-team-zhi" version="24.0.0" type="device">' +
    pages.map(buildPage).join('') +
    '</mxfile>';
  fs.mkdirSync(OUT, { recursive: true });
  const outFile = path.join(OUT, PREFIX + file);
  fs.writeFileSync(outFile, xml, 'utf8');
  console.log('written ' + path.basename(outFile) + '  ' + xml.length + ' bytes  ' + pages.length + ' page(s)');
}

/**
 * 造一个「行式容器」：swimlane 标题 + 若干文本行 + 可选分隔线 + 可选方法行。
 * 返回 { nodes, height }，容器高度按 startSize(30) + Σ行高 算好，绝不会溢出。
 */
function stackBox({ id, x, y, w = 340, title, fill, stroke, attrs = [], methods = [], parent, fontSize }) {
  const START = 30;
  const ROW = 22;
  const DIV = 8;
  const nodes = [
    {
      id, type: 'stack', x, y, w,
      h: START + attrs.length * ROW + (methods.length ? DIV + methods.length * ROW : 0),
      label: fontSize ? `<b><font style="font-size:${fontSize}px">${title}</font></b>` : `<b>${title}</b>`,
      fill, stroke, parent,
    },
  ];
  let cy = START;
  attrs.forEach((a, i) => {
    nodes.push({ id: `${id}_a${cy}`, type: 'stackRow', x: 0, y: cy, w, label: a, parent: id });
    cy += ROW;
  });
  if (methods.length) {
    nodes.push({ id: `${id}_div`, type: 'stackDiv', x: 0, y: cy, w, stroke, parent: id });
    cy += DIV;
    methods.forEach((m) => {
      nodes.push({ id: `${id}_m${cy}`, type: 'stackRow', x: 0, y: cy, w, label: m, parent: id });
      cy += ROW;
    });
  }
  return { nodes, height: cy };
}

/** 一行「用例 + include 子用例清单」 */
function useCaseRow(o) {
  const mainW = o.mainW || 200;
  const nodes = [{ id: o.id + '_m', type: 'main', label: o.label, x: o.x, y: o.y, w: mainW, h: 56, parent: o.parent }];
  const edges = [];
  if (o.subs && o.subs.length) {
    nodes.push({
      id: o.id + '_s', type: 'text', x: o.x + mainW + 60, y: o.y, w: o.subW || 260,
      h: Math.max(56, o.subs.length * 20),
      label: o.subs.map((s) => '· ' + s).join('<br>'), parent: o.parent,
    });
    edges.push({ id: o.id + '_e', from: o.id + '_m', to: o.id + '_s', style: 'include', label: '«include»' });
  }
  return { nodes, edges };
}

module.exports = {
  writeDiagram, stackBox, useCaseRow, KINDS, EDGES, S,
  esc, labelToValue, sanitizeHtmlLabel, assertValidValue, OUT,
};
