/**
 * 交付 / 归档实验报告（Word .doc）。
 *
 * 两个方向：
 *   默认（push）  把 _temp/report/filled.doc 写到桌面同名文件，再存档到 docs/reports/
 *   --pull        把桌面上那份（可能在 Word 里手工调过版式的）归档为正式版本，再存档到 docs/reports/
 *
 * 两种模式都：
 *   1) 先把桌面现有文件备份到 _archive/（带日期命名，已存在则跳过，绝不覆盖旧备份）
 *   2) 存档到 docs/reports/实验2—软件2504—xxx（已填写）.doc
 *   3) 由 _temp/report/content.txt 重新生成 docs/reports/实验2-报告正文.md
 *
 * 运行：node tools/_deliver-report.js [--pull] [--force] [--desktop="<路径>"]
 *
 * 历史教训（见 _archive/README.md）：
 *   · 备份步骤曾经无条件覆盖同名备份，第二次运行时把"原件备份"覆盖成了填充版。
 *     现在：带日期命名 + 已存在则跳过 + 与 filled.doc 同样大小则判定为"已填充"不再备份。
 *   · 本脚本曾有 TDZ Bug（sizeBefore 在第 33 行使用、第 42 行才 const 定义），
 *     只要当天备份不存在就抛 ReferenceError。现已把取值统一提前到使用点之前。
 *   · 桌面路径曾硬编码为 `Desktop\实验2—软件2504—xxx.doc`，文件被移进 `Desktop\study\` 后直接崩。
 *     现在按候选列表探测，并支持 --desktop 指定。
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const WORK = path.join(ROOT, '_temp', 'report');
const REP_DIR = path.join(ROOT, 'docs', 'reports');
const ARCH_DIR = path.join(ROOT, '_archive');
const DOC_NAME = '实验2—软件2504—xxx.doc';
const FILLED = path.join(WORK, 'filled.doc');
const CONTENT = path.join(WORK, 'content.txt');

// ---- 参数 ----
const argv = process.argv.slice(2);
const PULL = argv.includes('--pull');
const FORCE = argv.includes('--force');
const desktopArg = (argv.find((a) => a.startsWith('--desktop=')) || '').slice('--desktop='.length);

// ---- 桌面候选路径（按顺序探测第一个存在的）----
const DESKTOP_CANDIDATES = [
  desktopArg,
  path.join('C:\\Users\\TR\\OneDrive\\Desktop', DOC_NAME),
  path.join('C:\\Users\\TR\\OneDrive\\Desktop', 'study', DOC_NAME),
  path.join('C:\\Users\\TR\\Desktop', DOC_NAME),
  path.join('C:\\Users\\TR\\Desktop', 'study', DOC_NAME),
].filter(Boolean);

const exists = (p) => { try { return fs.statSync(p).isFile(); } catch { return false; } };
const sizeOf = (p) => fs.statSync(p).size;
const mtimeOf = (p) => fs.statSync(p).mtimeMs;
const rel = (p) => path.relative(ROOT, p) || p;

const desktopFile = DESKTOP_CANDIDATES.find(exists);
if (!desktopFile) {
  console.error('× 在以下位置都没找到报告 .doc：');
  for (const c of DESKTOP_CANDIDATES) console.error('    ' + c);
  console.error('  用 --desktop="<完整路径>" 指定，或 --pull 前先把文件放回桌面。');
  process.exit(1);
}
if (!exists(FILLED) && PULL) {
  // pull 模式不依赖 filled.doc，但后续 Markdown 生成需要 content.txt
}
if (!exists(CONTENT)) {
  console.error('× 找不到正文源：' + CONTENT);
  process.exit(1);
}

console.log('桌面文件：' + desktopFile + '  ' + sizeOf(desktopFile) + ' B');

// ---- 1) 备份桌面现有文件 ----
fs.mkdirSync(ARCH_DIR, { recursive: true });
const stamp = new Date().toISOString().slice(0, 10);
const backupName = PULL
  ? `实验2—软件2504—xxx.归档前备份-${stamp}.doc`
  : `实验2—软件2504—xxx.原始备份-${stamp}.doc`;
const backup = path.join(ARCH_DIR, backupName);

// 注意：所有 size 取值都在使用点之前完成，避免 TDZ。
const desktopSize = sizeOf(desktopFile);
const filledSize = exists(FILLED) ? sizeOf(FILLED) : -1;

if (fs.existsSync(backup)) {
  console.log('备份已存在，跳过 -> ' + rel(backup) + '  ' + sizeOf(backup) + ' B');
} else if (!PULL && desktopSize === filledSize) {
  console.log('! 桌面文件与 filled.doc 同样大小（' + desktopSize + ' B），判定为"已填充"，不再当作原件备份');
  console.log('  （若要找回填充前的版本，请用 OneDrive 的"版本历史记录"）');
} else {
  fs.copyFileSync(desktopFile, backup);
  console.log('备份 -> ' + rel(backup) + '  ' + sizeOf(backup) + ' B');
}

// ---- 2) 覆盖桌面 / 或反向拉取 ----
if (PULL) {
  console.log('pull 模式：桌面文件本身就是要归档的正式版本，不改写它。');
} else {
  if (!exists(FILLED)) {
    console.error('× 找不到填好的文件：' + FILLED + '（先跑 tools\\_report-fill2.ps1）');
    process.exit(1);
  }
  // 守卫：桌面文件比 filled.doc 新，说明有人在 Word 里手工改过版式，别用脚本产物盖掉它。
  if (!FORCE && mtimeOf(desktopFile) > mtimeOf(FILLED) + 1000) {
    console.error('× 桌面那份比 filled.doc 更新（桌面 ' + new Date(mtimeOf(desktopFile)).toLocaleString() +
      ' > 脚本 ' + new Date(mtimeOf(FILLED)).toLocaleString() + '）');
    console.error('  说明有人在 Word 里手工调过它。继续 push 会覆盖掉那些改动。');
    console.error('  想保留桌面版本 → node tools/_deliver-report.js --pull');
    console.error('  确实要用脚本产物覆盖 → 加 --force');
    process.exit(2);
  }
  fs.copyFileSync(FILLED, desktopFile);
  console.log('已写入桌面 -> ' + desktopFile + '  ' + desktopSize + ' B -> ' + sizeOf(desktopFile) + ' B');
}

// ---- 3) 存档到 docs/reports/ ----
const source = PULL ? desktopFile : FILLED;
fs.mkdirSync(REP_DIR, { recursive: true });
const archived = path.join(REP_DIR, '实验2—软件2504—xxx（已填写）.doc');
fs.copyFileSync(source, archived);
console.log('存档 -> ' + rel(archived) + '  ' + sizeOf(archived) + ' B');

// ---- 4) 由 content.txt 生成 Markdown 正文 ----
const raw = fs.readFileSync(CONTENT, 'utf8').split(/\r?\n/);
const out = ['# 实验二 软件设计基础 —— 报告正文', ''];
// IMG 行在 content.txt 里是绝对路径，Markdown 里换成项目内相对路径
const IMG_MAP = {
  'fig1.png': '../diagrams/exports/05-类图.png',
  'fig2.png': '../diagrams/exports/06-顺序图-拍照录题.png',
  'fig3.png': '../diagrams/exports/07-顺序图-智能组卷.png',
  'fig4.png': '../diagrams/exports/08-顺序图-注册登录.png',
  'fig5.jpg': '../diagrams/exports/09-顺序图-学情周报与家校协同.jpg',
  'fig6.jpg': '../diagrams/exports/10-顺序图-登录与成绩查询.jpg',
  'fig7.jpg': '../diagrams/exports/11-顺序图-教师端班级管理.jpg',
};
let figNo = 0;
for (const line of raw) {
  if (!line.trim()) continue;
  const i = line.indexOf('|');
  if (i < 1) continue;
  const marker = line.slice(0, i);
  const text = line.slice(i + 1);
  if (marker === 'H1') out.push('## ' + text, '');
  else if (marker === 'H2') out.push('### ' + text, '');
  else if (marker === 'P') out.push(text, '');
  else if (marker === 'CAP') out.push('*' + text + '*', '');
  else if (marker === 'IMG') {
    figNo++;
    const base = path.basename(text);
    const target = IMG_MAP[base];
    if (!target) console.log('  ! 未登记的配图，按原路径写入：' + base);
    const abs = path.join(REP_DIR, (target || base).replace(/\//g, path.sep));
    if (target && !fs.existsSync(abs)) console.log('  ! 图片不存在：' + target);
    out.push('![图 ' + figNo + '](' + (target || base) + ')', '');
  }
}
const md = path.join(REP_DIR, '实验2-报告正文.md');
fs.writeFileSync(md, out.join('\n'), 'utf8');
console.log('Markdown 正文 -> ' + rel(md) + '  （' + figNo + ' 张图）');
console.log('\n完成（' + (PULL ? 'pull' : 'push') + ' 模式）。');
