/**
 * UC 编号一致性核对（防止各文档编号再次漂移）。
 *
 * 背景：本项目曾同时存在三套家长端/教师端用例编号 ——
 *   · docs/01 与已交付的 docs/diagrams/01-总体用例图.drawio 一致（= 权威源）
 *   · tools/check-coverage.js 与 sql/README.md 是另一套（P-03~P-09 整体错位、T-11/T-12 互换）
 *   · docs/03 是第三套（学生端 UC-S-06 撞号）
 * 2026-10-12 已统一到 docs/01。本脚本是那次修正的回归护栏。
 *
 * 核对内容：
 *   1. 编号集合：docs/01 ↔ 总体用例图 ↔ check-coverage.js 三者必须完全相同
 *   2. 编号↔名称：docs/01 ↔ 总体用例图 ↔ check-coverage.js 必须语义一致
 *   3. 交叉引用：docs/02、docs/03、sql/README.md 里引用的每个编号都必须在 docs/01 中存在
 *
 * 运行：node tools/check-uc-ids.js     （退出码非 0 表示有不一致）
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const rd = (p) => fs.readFileSync(path.join(ROOT, p), 'utf8');

// ---- 权威源 A：docs/01 的用例清单表 ----
const d1 = {};
for (const m of rd('docs/01-系统总体框架与三端用例.md')
  .matchAll(/^\|\s*(UC-[CSTPA]-\d+)\s*\|\s*([^|]+?)\s*\|/gm)) {
  if (!d1[m[1]]) d1[m[1]] = m[2].replace(/\*\*/g, '').replace(/`/g, '').trim();
}

// ---- 权威源 B：已交付的总体用例图（drawio 里的节点标签） ----
const dw = {};
for (const m of rd('docs/diagrams/01-总体用例图.drawio').matchAll(/value="([^"]*UC-(?:C|S|T|P|A)-\d+[^"]*)"/g)) {
  const v = m[1].replace(/&lt;[^&]*?&gt;/g, '').replace(/<[^>]*>/g, '')
    .replace(/&#10;/g, ' ').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/\s+/g, ' ').trim();
  const id = (v.match(/UC-(?:C|S|T|P|A)-\d+/) || [])[0];
  if (id && !dw[id]) dw[id] = v.replace(id, '').trim();
}

// ---- 权威源 C：tools/check-coverage.js 的用例表 ----
const cov = {};
for (const m of rd('tools/check-coverage.js').matchAll(/\['(UC-[CSTPA]-\d+)',\s*'([^']+)'/g)) cov[m[1]] = m[2];

const ids = Object.keys(d1).sort();
const dwIds = Object.keys(dw).sort();
const covIds = Object.keys(cov).sort();

console.log(`用例数：docs/01=${ids.length}  总体用例图=${dwIds.length}  check-coverage=${covIds.length}`);

let bad = 0;
const setDiff = (a, b) => a.filter((x) => !b.includes(x));
const report = (label, diff) => {
  if (diff.length) { bad += diff.length; console.log(`  ✗ ${label}：${diff.join(', ')}`); }
  else console.log(`  ✓ ${label}`);
};

console.log('\n[1] 编号集合');
report('在 docs/01 不在 总体用例图', setDiff(ids, dwIds));
report('在 总体用例图 不在 docs/01', setDiff(dwIds, ids));
report('在 docs/01 不在 check-coverage', setDiff(ids, covIds));
report('在 check-coverage 不在 docs/01', setDiff(covIds, ids));

// 名称比对（归一化掉标点与括号，容忍"错题管理" vs "错题管理（查看/打印）"这类详略差异）
const norm = (s) => (s || '').replace(/[（）()\/、,，。.：:；;—\-\s]/g, '');
console.log('\n[2] 编号 ↔ 名称');
const cmp = (src, tagA, tagB) => {
  let n = 0;
  for (const id of ids) {
    const a = norm(src[id]), b = norm(dw[id] && tagB === 'drawio' ? dw[id] : cov[id]);
    if (!a || !b) continue;
    const head = (x) => x.slice(0, 3);
    if (!(a.startsWith(head(b)) || b.startsWith(head(a)) || a.includes(head(b)) || b.includes(head(a)))) {
      console.log(`  ✗ ${id}  ${tagA}="${src[id]}"  ≠  ${tagB}="${tagB === 'drawio' ? dw[id] : cov[id]}"`);
      n++; bad++;
    }
  }
  if (!n) console.log(`  ✓ docs/01 ↔ ${tagB} 名称全部一致`);
};
cmp(d1, 'docs/01', 'drawio');
cmp(d1, 'docs/01', 'coverage');

// ---- 交叉引用 ----
console.log('\n[3] 交叉引用是否都指向真实存在的编号');
const refs = {
  'docs/02-决策记录与后端选型.md': rd('docs/02-决策记录与后端选型.md'),
  'docs/03-用例规约明细.md': rd('docs/03-用例规约明细.md'),
  'docs/04-实验待办清单.md': fs.existsSync(path.join(ROOT, 'docs/04-实验待办清单.md'))
    ? rd('docs/04-实验待办清单.md') : '',
  'sql/README.md': rd('sql/README.md'),
  'docs/reports/实验2-报告正文.md': fs.existsSync(path.join(ROOT, 'docs/reports/实验2-报告正文.md'))
    ? rd('docs/reports/实验2-报告正文.md') : '',
};
for (const [file, text] of Object.entries(refs)) {
  const used = [...new Set([...text.matchAll(/UC-[CSTPA]-\d+/g)].map((m) => m[0]))];
  const missing = setDiff(used, ids);
  if (missing.length) { bad += missing.length; console.log(`  ✗ ${file} 引用了不存在的编号：${missing.join(', ')}`); }
  else console.log(`  ✓ ${file}（引用 ${used.length} 条，全部存在）`);
}

console.log('\n不一致总数 = ' + bad);
process.exit(bad === 0 ? 0 : 1);
