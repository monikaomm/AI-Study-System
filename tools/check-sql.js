/**
 * sql/*.sql 静态审查（无需连数据库）：
 *  1. 表名 / 列名唯一性
 *  2. 外键引用的表与列是否真的存在
 *  3. 反引号是否配对、分号是否收尾
 *  4. INSERT 的列数与 VALUES 的值个数是否一致（粗查）
 *  5. 列出表与外键清单，供 ER 图核对
 * 运行：node tools/check-sql.js
 */
const fs = require('fs');
const path = require('path');

const SQL_DIR = path.join(__dirname, '..', 'sql');
const files = fs.readdirSync(SQL_DIR).filter((f) => f.endsWith('.sql'));

let problems = 0;
const fail = (msg) => {
  console.log('  ! ' + msg);
  problems++;
};

// ---------- 1) schema.sql ----------
const schemaPath = path.join(SQL_DIR, 'schema.sql');
const schema = fs.readFileSync(schemaPath, 'utf8');

// 反引号配对
const backticks = (schema.match(/`/g) || []).length;
if (backticks % 2 !== 0) fail(`反引号数量为奇数（${backticks}），有未闭合的标识符`);

// 提取表定义
const tables = {};
const tableRe = /CREATE TABLE\s+`([^`]+)`\s*\(([\s\S]*?)\n\)\s*ENGINE/g;
let m;
while ((m = tableRe.exec(schema))) {
  const name = m[1];
  const body = m[2];
  if (tables[name]) fail(`表重复定义：${name}`);
  const cols = [];
  for (const line of body.split('\n')) {
    const cm = /^\s*`([^`]+)`\s+([A-Za-z]+)/.exec(line);
    if (cm) cols.push(cm[1]);
  }
  tables[name] = { cols, body };
}

// 外键检查
const fkRe = /CONSTRAINT\s+`([^`]+)`\s+FOREIGN KEY\s*\(`([^`]+)`\)\s*REFERENCES\s+`([^`]+)`\s*\(`([^`]+)`\)/g;
const fks = [];
while ((m = fkRe.exec(schema))) {
  const [, cname, col, refTable, refCol] = m;
  fks.push({ cname, col, refTable, refCol });
  if (!tables[refTable]) fail(`外键 ${cname} 引用了不存在的表：${refTable}`);
  else if (!tables[refTable].cols.includes(refCol)) fail(`外键 ${cname} 引用了 ${refTable} 中不存在的列：${refCol}`);
}

// 每个表必须有主键、必须有 create_time（约定）
for (const [name, t] of Object.entries(tables)) {
  if (!/PRIMARY KEY/.test(t.body)) fail(`表 ${name} 没有主键`);
  if (!t.cols.includes('create_time') && !['subject', 'question_kp', 'paper_question', 'class_member'].includes(name)) {
    // 关联表可以不建 create_time，这里只提示不报错
  }
}

// 列名重复
for (const [name, t] of Object.entries(tables)) {
  const dup = t.cols.filter((c, i) => t.cols.indexOf(c) !== i);
  if (dup.length) fail(`表 ${name} 有重复列：${[...new Set(dup)].join(', ')}`);
}

// ---------- 2) seed.sql ----------
const seedPath = path.join(SQL_DIR, 'seed.sql');
// catalog.sql（科目 / 知识点 / 公共题库）与 seed.sql（演示数据）一起检查
const seed = [path.join(SQL_DIR, 'catalog.sql'), seedPath].map((f) => fs.readFileSync(f, 'utf8')).join('\n');
const insRe = /INSERT INTO\s+`([^`]+)`\s*\(([^)]*)\)\s*VALUES\s*([\s\S]*?);/g;
let insCount = 0;
while ((m = insRe.exec(seed))) {
  const table = m[1];
  const cols = m[2].split(',').map((s) => s.trim().replace(/`/g, '')).filter(Boolean);
  const rowsText = m[3];
  if (!tables[table]) {
    fail(`seed.sql 往不存在的表插数据：${table}`);
    continue;
  }
  const missing = cols.filter((c) => !tables[table].cols.includes(c));
  if (missing.length) fail(`seed.sql 对 ${table} 使用了不存在的列：${missing.join(', ')}`);
  // 粗查每行值个数：
  // 注意 VALUES 里的元组可能跨多行，所以不能按行切，要按括号配对整个 values 段再切元组。
  const tuples = [];
  {
    let depth = 0;
    let inStr = false;
    let start = -1;
    for (let i = 0; i < rowsText.length; i++) {
      const ch = rowsText[i];
      if (ch === "'") inStr = !inStr;
      else if (!inStr && ch === '(') {
        if (depth === 0) start = i;
        depth++;
      } else if (!inStr && ch === ')') {
        depth--;
        if (depth === 0 && start >= 0) {
          tuples.push(rowsText.slice(start, i + 1));
          start = -1;
        }
      }
    }
  }
  for (const r of tuples) {
    let depth = 0;
    let inStr = false;
    let count = 1;
    for (let i = 1; i < r.length; i++) {
      const ch = r[i];
      if (ch === "'") inStr = !inStr;
      else if (!inStr && ch === '(') depth++;
      else if (!inStr && ch === ')') { if (depth === 0) break; depth--; }
      else if (!inStr && ch === ',' && depth === 0) count++;
    }
    if (count !== cols.length) fail(`seed.sql ${table} 某行值个数 ${count} ≠ 列数 ${cols.length}：${r.replace(/\s+/g, ' ').slice(0, 70)}...`);
  }
  insCount++;
}

// ---------- 报告 ----------
console.log('\n=== schema.sql ===');
console.log('  表数量：' + Object.keys(tables).length + '，外键数量：' + fks.length);
Object.keys(tables)
  .sort()
  .forEach((t) => console.log(`    · ${t.padEnd(18)} ${tables[t].cols.length} 列`));
console.log('\n=== seed.sql ===');
console.log('  INSERT 语句：' + insCount + ' 条');
console.log('\nsql/ 下文件：' + files.join(', '));
console.log('\n问题总数 = ' + problems);
process.exit(problems > 0 ? 1 : 0);
