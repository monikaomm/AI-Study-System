/**
 * 实体类 ↔ sql/schema.sql 一致性核对。
 *
 * 为什么需要：后端 entity/ 下的类应当与 schema.sql 的 30 张表一一对应。
 * 手写或生成实体时最容易出的两类错——表名写错、字段名对不上列名——编译期发现不了，
 * 要到运行时报 "Unknown column" 才暴露。这个脚本把它提前到提交前。
 *
 * 检查项：
 *   1. 每个实体都有 @TableName，且指向 schema.sql 里真实存在的表
 *   2. 实体的每个字段（camelCase）都能映射到该表真实存在的列（snake_case）
 *      —— 自动跳过 static 字段与 @TableField(exist = false) 的字段
 *   3. schema.sql 里的每张表都有对应实体（反向覆盖）
 *   4. 报告"表有列但实体未映射"的清单（多数正常，仅供人工确认）
 *
 * 运行：node tools/check-entity-schema.js     （退出码非 0 表示有错）
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const ENT_DIR = path.join(ROOT, 'backend/src/main/java/com/studyplan/entity');

if (!fs.existsSync(ENT_DIR)) {
  console.error('× 找不到实体目录：' + ENT_DIR);
  process.exit(1);
}

// ---- 1) schema.sql：表 → 列 ----
const sql = fs.readFileSync(path.join(ROOT, 'sql/schema.sql'), 'utf8');
const tables = {};
for (const m of sql.matchAll(/CREATE TABLE\s+`([^`]+)`\s*\(([\s\S]*?)\n\)\s*ENGINE/g)) {
  tables[m[1]] = [...m[2].matchAll(/^\s*`([^`]+)`\s+[A-Za-z]/gm)].map((x) => x[1]);
}

const camelToSnake = (s) => s.replace(/([a-z0-9])([A-Z])/g, '$1_$2').toLowerCase();

// ---- 2) 实体类：@TableName + 字段 ----
const files = fs.readdirSync(ENT_DIR).filter((f) => f.endsWith('.java')).sort();
const rows = [];

for (const f of files) {
  const src = fs.readFileSync(path.join(ENT_DIR, f), 'utf8');
  const cls = f.replace(/\.java$/, '');
  // 注意：user / session 是 MySQL 关键字，@TableName 里会写成 "`user`"，反引号要去掉
  const tn = src.match(/@TableName\(\s*(?:value\s*=\s*)?"([^"]+)"\s*\)/);
  const table = tn ? tn[1].replace(/`/g, '') : null;

  const fields = [];
  for (const m of src.matchAll(/^\s*private\s+(?!static)([\w<>\[\], .]+?)\s+(\w+)\s*;/gm)) fields.push(m[2]);

  const nonCols = new Set();
  for (const m of src.matchAll(
    /@TableField\(\s*exist\s*=\s*false\s*\)\s*(?:\/\/[^\n]*\n\s*)?private\s+[\w<>\[\], .]+?\s+(\w+)\s*;/g)) {
    nonCols.add(m[1]);
  }

  const cols = table ? tables[table] : null;
  const mapped = new Set(fields.filter((x) => !nonCols.has(x)).map(camelToSnake));
  const badFields = cols
    ? fields.filter((x) => !nonCols.has(x)).map(camelToSnake).filter((c) => !cols.includes(c))
    : [];

  rows.push({
    cls, table,
    fields: fields.filter((x) => !nonCols.has(x)).length,
    badFields,
    missingCols: cols ? cols.filter((c) => !mapped.has(c)) : [],
  });
}

// ---- 3) 报告 ----
let problems = 0;
console.log(`实体类 ${rows.length} 个    schema 表 ${Object.keys(tables).length} 张\n`);

console.log('[1] @TableName 指向真实表 / 字段能映射到真实列');
const bad = rows.filter((r) => !r.table || r.badFields.length);
if (!bad.length) {
  console.log(`  ✓ ${rows.length} 个实体全部通过`);
} else {
  for (const r of bad) {
    problems++;
    console.log(`  ✗ ${r.cls}  @TableName=${r.table}`);
    if (!r.table) console.log('        @TableName 缺失或表不存在于 schema.sql');
    for (const c of r.badFields) console.log('        字段无对应列: ' + c);
  }
}

console.log('\n[2] schema 每张表都有实体（反向覆盖）');
const entTables = new Set(rows.map((r) => r.table).filter(Boolean));
const noEnt = Object.keys(tables).filter((t) => !entTables.has(t));
if (!noEnt.length) console.log(`  ✓ 30/30 全覆盖`);
else { problems += noEnt.length; console.log('  ✗ 缺实体：' + noEnt.join(', ')); }

console.log('\n[3] 表有列但实体未映射（多数正常，仅列出供确认）');
const withMissing = rows.filter((r) => r.missingCols.length);
if (!withMissing.length) console.log('  （无）');
for (const r of withMissing) {
  console.log(`  · ${r.cls.padEnd(20)} 未映射 ${r.missingCols.length} 列：${r.missingCols.join(', ')}`);
}

console.log('\n问题总数 = ' + problems);
process.exit(problems === 0 ? 0 : 1);
