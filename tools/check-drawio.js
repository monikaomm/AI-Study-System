/**
 * 图结构自检：解析 .drawio，检查几何合法性、是否超出页面、以及同级可见元素是否重叠。
 * 用法：node tools/check-drawio.js
 * 说明：容器（lane/boundary）不参与重叠判定，只检查它们的孩子之间。
 */
const fs = require('fs');
const path = require('path');

const DIR = path.join(__dirname, '..', 'docs', 'diagrams');
const CONTAINERS = /swimlane|rounded=0;html=1;dashed=1/;
const ACTOR = /umlActor/;
const TEXTUAL = /^(text|legend|note|shape=note)/;

function unesc(s) {
  return String(s)
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&amp;/g, '&');
}

/**
 * 从 `<mxCell ...>` 开始标签里安全地取属性串。
 * 不能用「非 > 字符」的朴素写法 —— value 里会出现 &gt; 实体（例如加粗标题的标签），
 * 那种写法会让匹配提前截断，属性顺序一变就取不到后面的 geometry。
 * 这里逐字符扫描，跳过引号内的内容。
 */
function readAttrs(str, from) {
  let i = from;
  let out = '';
  let quote = null;
  while (i < str.length) {
    const ch = str[i];
    out += ch;
    if (quote) {
      if (ch === quote) quote = null;
    } else if (ch === '"' || ch === "'") {
      quote = ch;
    } else if (ch === '>') {
      break;
    }
    i++;
  }
  return { attrs: out.slice(0, -1), end: i + 1 };
}

function attrOf(attrs, k) {
  const r = new RegExp(k + '="([^"]*)"').exec(attrs);
  return r ? unesc(r[1]) : '';
}

function parse(xml) {
  const cells = [];
  const geo = {};
  const tagRe = /<mxCell\b/g;
  let m;
  while ((m = tagRe.exec(xml))) {
    const { attrs, end } = readAttrs(xml, m.index + '<mxCell'.length);
    const id = attrOf(attrs, 'id');
    cells.push({
      id,
      value: attrOf(attrs, 'value'),
      style: attrOf(attrs, 'style'),
      vertex: attrOf(attrs, 'vertex'),
      edge: attrOf(attrs, 'edge'),
      parent: attrOf(attrs, 'parent'),
    });
    // 紧随其后的 mxGeometry（可能在下一行，也可能是自闭合）
    const gm = /^\s*<mxGeometry\b/.exec(xml.slice(end));
    if (gm) {
      const g = readAttrs(xml, end + gm[0].length);
      const num = (k) => {
        const r = new RegExp(k + '="([-\\d.]+)"').exec(g.attrs);
        return r ? parseFloat(r[1]) : null;
      };
      if (id) geo[id] = { x: num('x'), y: num('y'), w: num('width'), h: num('height') };
    }
  }
  const pages = [];
  const pageRe = /<diagram\b([^>]*)>([\s\S]*?)<\/diagram>/g;
  while ((m = pageRe.exec(xml))) {
    const nm = /name="([^"]*)"/.exec(m[1]);
    const body = m[2];
    const pw = /pageWidth="(\d+)"/.exec(body);
    const ph = /pageHeight="(\d+)"/.exec(body);
    pages.push({ name: nm ? unesc(nm[1]) : '?', pageW: pw ? +pw[1] : 0, pageH: ph ? +ph[1] : 0, body });
  }
  return { cells, geo, pages };
}

function overlaps(a, b, pad = 2) {
  return a.x + pad < b.x + b.w && b.x + pad < a.x + a.w && a.y + pad < b.y + b.h && b.y + pad < a.y + a.h;
}

let problems = 0;
for (const f of fs.readdirSync(DIR).filter((x) => x.endsWith('.drawio'))) {
  const xml = fs.readFileSync(path.join(DIR, f), 'utf8');
  const { cells, geo, pages } = parse(xml);
  console.log('\n=== ' + f + ' ===');
  for (const p of pages) {
    const ids = new Set();
    const list = [];
    // 1) 属性值合法性：value 里出现裸 < > 或换行 → XML 非法，draw.io 解析失败/丢内容
    //    （这是"图表错位"的真正元凶，必须为 0）
    const rawCells = p.body.match(/<mxCell\b[\s\S]*?(?:\/>|<\/mxCell>)/g) || [];
    for (const raw of rawCells) {
      const vm = /value="([^"]*)"/.exec(raw);
      if (!vm) continue;
      const v = vm[1];
      const stripped = v.replace(/&(?:lt|gt|amp|quot|apos|#\d+|#x[0-9a-fA-F]+);/g, '');
      if (/[<>\n\r]/.test(stripped)) {
        console.log('  ! 属性值含非法字符（裸 < > 或换行 → XML 非法）: ' + (v.slice(0, 40) || '(空)'));
        problems++;
      }
    }
    // 2) 换行必须写成实体，否则 draw.io 解析 XML 时会报 invalid attribute character
    const badBr = (p.body.match(/value="[^"]*(?<!&lt;)br>/g) || []).length;
    if (badBr) {
      console.log('  ! 有 ' + badBr + ' 处 value 里出现裸 <br>（应为 &lt;br&gt;）');
      problems++;
    }
    for (const c of cells) {
      const id = c.id;
      if (!id || c.edge === '1' || c.vertex !== '1') continue;
      if (/_l$/.test(id)) continue; // 连线上的 «include» 标签，几何在父 edge 内
      const box = geo[id];
      // x 可以为空：stackLayout 容器的子元素由布局决定 x，只给 y / width / height
      if (!box || (box.y == null && box.w == null && box.h == null)) {
        console.log('  ! 缺少 geometry: ' + id);
        problems++;
        continue;
      }
      if (ids.has(id)) {
        console.log('  ! 重复 id: ' + id);
        problems++;
      }
      ids.add(id);
      list.push({ id, label: c.value, style: c.style, ...box });
    }
    // 0) 连线端点是否都存在
    const edgeRe = /<mxCell\b([^>]*?edge="1"[^>]*?)\/?>/g;
    let em;
    while ((em = edgeRe.exec(p.body))) {
      const g = (k) => {
        const r = new RegExp(k + '="([^"]*)"').exec(em[1]);
        return r ? unesc(r[1]) : '';
      };
      for (const end of ['source', 'target']) {
        const v = g(end);
        if (v && !ids.has(v)) {
          console.log('  ! 连线 ' + g('id') + ' 的 ' + end + ' 指向不存在的元素: ' + v);
          problems++;
        }
      }
    }
    const leaves = list.filter((n) => !CONTAINERS.test(n.style) || (n.style.startsWith('swimlane') && false));
    // 容器 = swimlane 或 dashed boundary
    const cont = list.filter((n) => n.style.includes('swimlane') || (n.style.includes('dashed=1') && n.style.includes('fillColor=none')));
    console.log('  page "' + p.name + '" ' + p.pageW + 'x' + p.pageH + '  元素=' + list.length + '（容器 ' + cont.length + '）');

    // 1) 越界
    for (const n of list) {
      const h = n.style.includes('umlActor') ? n.h + 34 : n.h; // 参与者名字在小人下方
      if (n.x < -1 || n.y < -1 || n.x + n.w > p.pageW + 1 || n.y + h > p.pageH + 1) {
        console.log('  ! 超出页面: ' + n.id + ' [' + n.label.replace(/<[^>]+>/g, '').slice(0, 18) + '] ' + n.x + ',' + n.y + ' ' + n.w + 'x' + n.h);
        problems++;
      }
    }
    // 参与者标签实际占位：文字宽 ≈ 13px × 字符数（中文按 1 字算），高 34
    const actorBox = (n) => {
      const half = Math.max(n.w / 2, (n.label.replace(/<[^>]+>/g, '').length * 13) / 2);
      return { x: n.x + n.w / 2 - half - 2, y: n.y + n.h, w: half * 2 + 4, h: 30 };
    };
    // 无边框纯文字块（text 样式）：估算真实文字占位，避免把不可见的空白矩形当成图形区域。
    // 字宽按 draw.io 的实测渲染宽度：中文 ≈ 0.8em（12px → 9.6? 实测约 14px），
    // 这里统一用「字号 × 1.17 / 字（中文）」「字号 × 0.58 / 字（英文）」并做保守估计。
    const textBox = (n) => {
      let maxCols = 0;
      let lines = 0;
      for (const raw of unesc(n.label).split(/<br\s*\/?>/i)) {
        const clean = raw.replace(/<[^>]+>/g, '');
        let cols = 0;
        for (const ch of clean) cols += /[\u2E80-\u9FFF\uFF00-\uFFEF]/.test(ch) ? 14 : 7;
        maxCols = Math.max(maxCols, cols);
        lines++;
      }
      const w = Math.min(n.w, maxCols);
      const h = Math.min(n.h, lines * 17);
      return { x: n.x, y: n.y + (n.h - h) / 2, w, h };
    };
    const shapeBox = (n) => {
      if (n.style.includes('umlActor')) return actorBox(n);
      if (/^text;/.test(n.style) || n.style.startsWith('text;')) return textBox(n);
      return { x: n.x, y: n.y, w: n.w, h: n.h };
    };
    // 4) 同级重叠（同一个 parent 下的非容器元素）
    //    顺序图跳过：消息标签本来就会横跨激活条，属于正常画法。
    const isSeq = /顺序图/.test(p.name);
    const byParent = {};
    for (const n of list) {
      if (cont.includes(n)) continue;
      if (CONTAINERS.test(n.style) && !TEXTUAL.test(n.style)) continue;
      const pr = (p.body.match(new RegExp('id="' + n.id + '"[^>]*parent="([^"]*)"')) || [])[1] || '1';
      (byParent[pr] = byParent[pr] || []).push(n);
    }
    for (const pr of Object.keys(byParent)) {
      const arr = byParent[pr];
      if (isSeq) break; // 顺序图不检查重叠
      for (let i = 0; i < arr.length; i++) {
        for (let j = i + 1; j < arr.length; j++) {
          const a = arr[i];
          const b = arr[j];
          const ab = shapeBox(a);
          const bb = shapeBox(b);
          if (overlaps(ab, bb)) {
            console.log(
              '  ! 重叠: [' + a.label.replace(/<[^>]+>/g, '').slice(0, 14) + '] (' + JSON.stringify(ab) + ') × [' + b.label.replace(/<[^>]+>/g, '').slice(0, 14) + '] (' + JSON.stringify(bb) + ')'
            );
            problems++;
          }
        }
      }
    }
    // 3) 空标签顶点（激活条 / 泳道容器允许为空）
    for (const n of list) {
      if (n.label) continue;
      if (n.style.includes('swimlane')) continue;
      if (n.w <= 16) continue; // 顺序图的激活条
      console.log('  · 空标签顶点: ' + n.id);
    }
  }
}
console.log('\n问题总数 = ' + problems);
