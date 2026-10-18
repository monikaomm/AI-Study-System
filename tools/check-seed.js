/**
 * seed.sql 数据一致性 + schema.sql 注释自一致性检查（不需要连数据库）
 *
 * 为什么需要它：check-sql.js 只查结构与外键引用，查不出"演示数据之间算不平"的问题。
 * 本次被外部评审抓到的 4 个问题里有 3 个正是这一类：
 *   · 作业配了 4 题、却只写了 3 条作答，得分还是 20 分
 *   · 通知文案说"剩 2 道判别式题"，biz_id 却指向另一条任务
 *   · schema 注释里"共 29 张 / 批 3 共 9 张"与实际数量不符
 * 现在把这些不变量固化成脚本，改数据后跑一次就能发现。
 *
 * 运行：node tools/check-seed.js
 */
const fs = require('fs');
const path = require('path');

const SQL_DIR = path.join(__dirname, '..', 'sql');
const schemaSql = fs.readFileSync(path.join(SQL_DIR, 'schema.sql'), 'utf8');
// 基础数据（catalog.sql：科目 / 知识点 / 公共题库）与演示数据（seed.sql）一起检查：演示数据引用基础数据的 id
const seedSql = ['catalog.sql', 'seed.sql'].map((f) => fs.readFileSync(path.join(SQL_DIR, f), 'utf8')).join('\n');
const readmePath = path.join(SQL_DIR, 'README.md');
const readme = fs.existsSync(readmePath) ? fs.readFileSync(readmePath, 'utf8') : '';

let problems = 0;
const fail = (msg) => {
  console.log('  ✗ ' + msg);
  problems++;
};
const ok = (msg) => console.log('  ✓ ' + msg);

// ============================ 解析 ============================
function parseVal(raw) {
  const s = raw.trim();
  if (/^null$/i.test(s)) return null;
  const str = /^'([\s\S]*)'$/.exec(s);
  if (str) return str[1].replace(/''/g, "'");
  if (/^-?\d+(\.\d+)?$/.test(s)) return Number(s);
  return { __expr: s };
}

function splitTop(s) {
  const out = [];
  let depth = 0;
  let inStr = false;
  let cur = '';
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (ch === "'") {
      if (inStr && s[i + 1] === "'") {
        cur += "''";
        i++;
        continue;
      }
      inStr = !inStr;
      cur += ch;
    } else if (!inStr && (ch === '(' || ch === '[' || ch === '{')) {
      depth++;
      cur += ch;
    } else if (!inStr && (ch === ')' || ch === ']' || ch === '}')) {
      depth--;
      cur += ch;
    } else if (!inStr && ch === ',' && depth === 0) {
      out.push(cur);
      cur = '';
    } else {
      cur += ch;
    }
  }
  if (cur.trim() !== '') out.push(cur);
  return out.map(parseVal);
}

/** 解析所有 INSERT，返回 table -> [{ cols, rows }]（保留每条语句，便于推算自增 id） */
function parseInserts(sql) {
  const stmts = {};
  const re = /INSERT INTO\s+`([^`]+)`\s*\(([^)]*)\)\s*VALUES/gi;
  let m;
  while ((m = re.exec(sql))) {
    const table = m[1];
    const cols = m[2].split(',').map((s) => s.trim().replace(/`/g, '')).filter(Boolean);
    let i = re.lastIndex;
    let depth = 0;
    let inStr = false;
    let start = -1;
    const tuples = [];
    for (; i < sql.length; i++) {
      const ch = sql[i];
      if (ch === "'") {
        if (inStr && sql[i + 1] === "'") {
          i++;
          continue;
        }
        inStr = !inStr;
      } else if (!inStr) {
        if (ch === '(') {
          if (depth === 0) start = i;
          depth++;
        } else if (ch === ')') {
          depth--;
          if (depth === 0 && start >= 0) {
            tuples.push(sql.slice(start, i + 1));
            start = -1;
          }
        } else if (ch === ';' && depth === 0) {
          break;
        }
      }
    }
    re.lastIndex = i;
    (stmts[table] = stmts[table] || []).push({
      cols,
      rows: tuples.map((t) => splitTop(t.slice(1, -1))),
    });
  }
  return stmts;
}

/**
 * 展平成 table -> { cols, rows: [对象] }。
 * seed 里大多数表没写 id（靠 AUTO_INCREMENT），这里按 MySQL 规则补：
 * 同一张表内按插入顺序从 1 递增；若某条语句显式给了 id，则 nextId 跟着抬高。
 * 这样 biz_id / 外键这类"按 id 引用"的检查才有意义。
 */
function flatten(stmts) {
  const tables = {};
  for (const [table, list] of Object.entries(stmts)) {
    const cols = list[0].cols;
    const rows = [];
    let nextId = 1;
    for (const st of list) {
      for (const raw of st.rows) {
        const o = Object.fromEntries(st.cols.map((c, i) => [c, raw[i]]));
        if (st.cols.includes('id')) {
          if (typeof o.id === 'number') nextId = Math.max(nextId, o.id + 1);
        } else {
          o.__autoId = nextId;
          o.id = nextId;
          nextId++;
        }
        rows.push(o);
      }
    }
    tables[table] = { cols, rows };
  }
  return tables;
}

const T = flatten(parseInserts(seedSql));
const A = (table) => (T[table] ? T[table].rows : []);
/** 只把字面量数字当数字（DATE_ADD(NOW(), ...) 之类的表达式返回 null，不参与算术比较） */
const num = (v) => (typeof v === 'number' ? v : null);

// ==================== 1. schema.sql 注释自一致 ====================
console.log('\n=== 1. schema.sql 注释与实际数量是否一致 ===');
const tableNames = [...schemaSql.matchAll(/CREATE TABLE\s+`([^`]+)`/g)].map((m) => m[1]);

const totalDecl = /表清单（共\s*(\d+)\s*张/.exec(schemaSql);
if (!totalDecl) fail('结尾"表清单（共 N 张）"注释找不到');
else if (Number(totalDecl[1]) !== tableNames.length) {
  fail(`注释写"共 ${totalDecl[1]} 张"，实际有 ${tableNames.length} 张 CREATE TABLE`);
} else ok(`"共 ${totalDecl[1]} 张" 与实际一致`);

// 分批注释：(标题, 声明张数, 续行里列出的表)
const batchRe = /批\s*(\d+)（[^，]*，\s*(\d+)\s*张）[：:]([\s\S]*?)(?=\n--\s*批\s*\d+|\n--\s*设计约定|\n--\s*=)/g;
let bm;
let batchAll = [];
let batchFound = 0;
while ((bm = batchRe.exec(schemaSql))) {
  batchFound++;
  const [, no, declared, rest] = bm;
  const listed = (rest.match(/[a-z_]{3,}/g) || []).filter((x) => tableNames.includes(x));
  batchAll.push(...listed);
  if (Number(declared) !== listed.length) {
    fail(`批 ${no} 注释写 "${declared} 张"，实际列了 ${listed.length} 张：${listed.join(', ')}`);
  } else ok(`批 ${no} 声明 ${declared} 张、实际列 ${listed.length} 张`);
}
if (!batchFound) fail('找不到分批执行注释');
const dupBatch = batchAll.filter((t, i) => batchAll.indexOf(t) !== i);
const missingInBatch = tableNames.filter((t) => !batchAll.includes(t));
if (dupBatch.length) fail(`分批注释里重复出现：${[...new Set(dupBatch)].join(', ')}`);
if (missingInBatch.length) fail(`分批注释里漏掉的表：${missingInBatch.join(', ')}`);
if (!dupBatch.length && !missingInBatch.length) ok(`分批注释覆盖全部 ${tableNames.length} 张表，无重复无遗漏`);

// README 里"导入后自检（期望 A / B / C）"
const expectLine = /自检[^\n]*期望\s*(\d+)\s*\/\s*(\d+)\s*\/\s*(\d+)/.exec(readme);
if (expectLine) {
  const [a, b, c] = [Number(expectLine[1]), Number(expectLine[2]), Number(expectLine[3])];
  const actual = [tableNames.length, A('question').length, A('wrong_question').length];
  if (a !== actual[0] || b !== actual[1] || c !== actual[2]) {
    fail(`README「自检期望 ${a} / ${b} / ${c}」与实际（表 ${actual[0]} / question ${actual[1]} / wrong_question ${actual[2]}）不一致`);
  } else ok(`README 自检期望 ${a} / ${b} / ${c} 与实际一致`);
} else {
  console.log('  · README 里没找到"期望 A / B / C"自检语句，跳过');
}

// ==================== 2. seed 内部引用完整性 ====================
console.log('\n=== 2. seed 数据的外键引用是否都存在 ===');
// 注意：外键必须"按表 + 按列"定位。只按列名匹配会误判
// （例如 knowledge_point.parent_id 会被错当成 family_binding.parent_id → user.id）。
const fks = [];
const tblRe = /CREATE TABLE\s+`([^`]+)`\s*\(([\s\S]*?)\n\)\s*ENGINE/g;
let tm;
while ((tm = tblRe.exec(schemaSql))) {
  const table = tm[1];
  for (const fm of tm[2].matchAll(
    /CONSTRAINT\s+`[^`]+`\s+FOREIGN KEY\s*\(`([^`]+)`\)\s*REFERENCES\s+`([^`]+)`\s*\(`([^`]+)`\)/g
  )) {
    fks.push({ table, col: fm[1], refTable: fm[2], refCol: fm[3] });
  }
}

let fkChecked = 0;
for (const fk of fks) {
  const t = T[fk.table];
  if (!t || !t.cols.includes(fk.col)) continue;
  const refRows = A(fk.refTable);
  if (!refRows.length) continue; // 被引用表在 seed 里没有数据，无从校验
  const ids = new Set(refRows.map((r) => r[fk.refCol]));
  for (const r of t.rows) {
    const v = r[fk.col];
    if (v == null) continue;
    fkChecked++;
    if (typeof v === 'number' && !ids.has(v)) {
      fail(`${fk.table}.${fk.col} = ${v}，但 ${fk.refTable}.${fk.refCol} 里没有这个值（seed 未插入该行）`);
    }
  }
}
ok(`检查了 ${fkChecked} 处外键取值（共 ${fks.length} 条外键约束）`);

// ==================== 3. 作业 / 作答 / 得分 三方对齐 ====================
console.log('\n=== 3. 作业数据三方对齐（配题数 / 作答数 / 得分 / 提交状态） ===');
const papers = A('paper');
const paperQ = A('paper_question');
const paperS = A('paper_student');
const ansRec = A('answer_record');
for (const p of papers) {
  const qs = paperQ.filter((x) => x.paper_id === p.id);
  const qSum = qs.reduce((s, x) => s + (num(x.score) || 0), 0);
  if (num(p.total_score) !== qSum) fail(`paper#${p.id} total_score=${p.total_score}，但 paper_question 分值合计 ${qSum}`);
  else ok(`paper#${p.id} total_score(${p.total_score}) = 配题分值合计`);
  for (const ps of paperS.filter((x) => x.paper_id === p.id)) {
    const mine = ansRec.filter((x) => x.paper_id === p.id && x.student_id === ps.student_id);
    const mySum = mine.reduce((s, x) => s + (num(x.score) || 0), 0);
    if (num(ps.score) != null && mySum !== num(ps.score)) {
      fail(`paper#${p.id} 学生 ${ps.student_id}: paper_student.score=${ps.score}，但作答得分合计 ${mySum}（${mine.length} 条）`);
    } else ok(`paper#${p.id} 学生 ${ps.student_id}: 得分 ${mySum} 与 paper_student.score 一致`);
    if (Number(ps.submit_status) >= 1 && mine.length !== qs.length) {
      fail(`paper#${p.id} 学生 ${ps.student_id}: submit_status=${ps.submit_status}（已提交）却只有 ${mine.length} 条作答，配题 ${qs.length} 道`);
    } else if (Number(ps.submit_status) >= 1) ok(`paper#${p.id} 学生 ${ps.student_id}: 已提交且 ${mine.length} 题全部有作答记录`);
  }
  const submitted = paperS.filter((x) => x.paper_id === p.id && Number(x.submit_status) >= 1).length;
  if (num(p.submit_count) != null && submitted !== num(p.submit_count)) {
    fail(`paper#${p.id} submit_count=${p.submit_count}，实际已提交 ${submitted} 人`);
  } else if (num(p.submit_count) != null) ok(`paper#${p.id} submit_count 与实际一致`);
  const total = paperS.filter((x) => x.paper_id === p.id).length;
  if (num(p.student_total) != null && total !== num(p.student_total)) {
    fail(`paper#${p.id} student_total=${p.student_total}，实际发放 ${total} 人`);
  }
}

// ---- 3b. 主观题必须"人工批阅"：作答不得被自动判分 ----
// 依据：课程内定「主观题不做生成式 / 自动判分」，学生提交后只置 grade_status=1（待批阅），
// 由教师人工写 score / grade_status=2 / graded_at / grader_id。详见 sql/README.md 第八节。
const subjectiveIds = new Set(A('question').filter((q) => q.type === 'SUBJECTIVE').map((q) => q.id));
const subjAns = ansRec.filter((x) => subjectiveIds.has(x.question_id));
if (!subjectiveIds.size) {
  ok('seed 里没有主观题，跳过"主观题待批阅"校验');
} else if (!subjAns.length) {
  ok(`seed 有 ${subjectiveIds.size} 道主观题但无作答记录，跳过`);
} else {
  for (const ar of subjAns) {
    const g = Number(ar.grade_status);
    if (g === 1) {
      const bad = [];
      if (ar.is_correct != null) bad.push(`is_correct=${ar.is_correct}`);
      if (ar.score != null) bad.push(`score=${ar.score}`);
      if (bad.length) {
        fail(`主观题 question#${ar.question_id} 待批阅却已判分（${bad.join('、')}），违反"主观题不自动判分"`);
      } else {
        ok(`主观题 question#${ar.question_id}：待批阅、未判分（grade_status=1）`);
      }
    } else if (g === 2) {
      if (num(ar.score) == null) fail(`主观题 question#${ar.question_id} 已批阅（grade_status=2）但没有 score`);
      else ok(`主观题 question#${ar.question_id}：已人工批阅，得分 ${ar.score}`);
    } else {
      fail(`主观题 question#${ar.question_id} 的 grade_status=${ar.grade_status}，主观题只能是 1 待批阅或 2 已批阅`);
    }
  }
}

// ==================== 4. 错题分类统计与明细对齐 ====================
console.log('\n=== 4. wrong_category 统计与 wrong_question 明细是否对得上 ===');
// 注意列名：wrong_question 用 question_type，wrong_category 用 type
const wqs = A('wrong_question').filter((x) => Number(x.recognize_status) === 1);
for (const c of A('wrong_category')) {
  const n = wqs.filter(
    (x) =>
      x.student_id === c.student_id &&
      x.subject_id === c.subject_id &&
      x.question_type === c.type &&
      x.chapter === c.chapter
  ).length;
  if (n !== num(c.cnt)) {
    fail(`wrong_category(${c.student_id},${c.subject_id},${c.type},${c.chapter}) cnt=${c.cnt}，明细实际 ${n} 条`);
  } else ok(`wrong_category(${c.type},${c.chapter}) cnt=${c.cnt} 与明细一致`);
}

// ==================== 5. 打卡 / 任务 / 班级人数 ====================
console.log('\n=== 5. 其余缓存字段与业务约束 ===');
for (const t of A('plan_task')) {
  const ci = A('plan_checkin').filter((x) => x.task_id === t.id);
  const ciSum = ci.reduce((s, x) => s + (num(x.done_cnt) || 0), 0);
  if (ciSum > (num(t.done_cnt) || 0)) {
    fail(`plan_task#${t.id} done_cnt=${t.done_cnt}，但打卡累计 ${ciSum} 题，明细大于汇总`);
  } else ok(`plan_task#${t.id} done_cnt=${t.done_cnt} ≥ 打卡累计 ${ciSum}`);
  if (t.task_type === 'PRACTICE' && (num(t.done_cnt) || 0) > (num(t.question_cnt) || 0)) {
    fail(`plan_task#${t.id} done_cnt=${t.done_cnt} 超过 question_cnt=${t.question_cnt}`);
  }
}
for (const c of A('clazz')) {
  const n = A('class_member').filter((x) => x.clazz_id === c.id && Number(x.join_status) === 1).length;
  if (num(c.member_count) != null && n !== num(c.member_count)) fail(`clazz#${c.id} member_count=${c.member_count}，实际成员 ${n} 人`);
  else ok(`clazz#${c.id} member_count=${c.member_count} 与实际一致`);
}
// 学生绑定家长数上限 3、家长绑定孩子数上限 5
const byStudent = {};
const byParent = {};
for (const b of A('family_binding').filter((x) => x.status === 'BOUND')) {
  byStudent[b.student_id] = (byStudent[b.student_id] || 0) + 1;
  byParent[b.parent_id] = (byParent[b.parent_id] || 0) + 1;
}
for (const [sid, n] of Object.entries(byStudent)) {
  if (n > 3) fail(`学生 ${sid} 绑定了 ${n} 位家长，超过上限 3`);
  else ok(`学生 ${sid} 绑定家长数 ${n} ≤ 3`);
}
for (const [pid, n] of Object.entries(byParent)) {
  if (n > 5) fail(`家长 ${pid} 绑定了 ${n} 个孩子，超过上限 5`);
  else ok(`家长 ${pid} 绑定孩子数 ${n} ≤ 5`);
}
// 未确认的拍照错题不应计入分类统计
const pending = A('wrong_question').filter((x) => Number(x.recognize_status) === 0);
if (pending.length) ok(`存在 ${pending.length} 条"待确认"错题（未计入 wrong_category，符合"未确认不落库"规则）`);

// ==================== 6. notification.biz_id 指向是否正确 ====================
console.log('\n=== 6. 通知 biz_id 的指向（多态引用，schema 里没法建外键） ===');
// biz_id 是"按 type 指向不同表"的多态字段，所以只能在这里按约定校验
const BIZ_TABLE = {
  HOMEWORK: 'paper',
  WEEKLY: 'report',
  BIND: 'family_binding',
  FEEDBACK: 'report',
};
for (const n of A('notification')) {
  const t = n.type;
  const table = t === 'REMIND' ? (n.sub_type === 'PLAN' ? 'plan_task' : n.sub_type === 'WRONG' ? 'wrong_question' : null) : BIZ_TABLE[t];
  if (!table || n.biz_id == null) continue;
  const rows = A(table);
  const hit = rows.find((r) => r.id === n.biz_id);
  if (!hit) {
    fail(`通知"${n.title}"type=${t}${n.sub_type ? '/' + n.sub_type : ''} 的 biz_id=${n.biz_id} 在 ${table} 里不存在`);
    continue;
  }
  // 文案里若写了"还剩 N 道"，要和目标的实际剩余题量对得上
  const md = /还剩\s*(\d+)\s*道/.exec(String(n.content || ''));
  if (md && table === 'plan_task') {
    const left = (num(hit.question_cnt) || 0) - (num(hit.done_cnt) || 0);
    if (Number(md[1]) !== left) {
      fail(`通知"${n.title}"文案说"还剩 ${md[1]} 道"，但指向的 plan_task#${hit.id} 实际还剩 ${left} 道（question_cnt=${hit.question_cnt}, done_cnt=${hit.done_cnt}）`);
    } else ok(`通知"${n.title}"文案"还剩 ${md[1]} 道"与 plan_task#${hit.id} 一致`);
  } else {
    ok(`通知"${n.title}"biz_id=${n.biz_id} 指向 ${table} 有效行`);
  }
}

// ==================== 汇总 ====================
console.log('\n问题总数 = ' + problems);
process.exit(problems > 0 ? 1 : 0);

