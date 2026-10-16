/**
 * 准备实验二报告用的图片素材：
 *   1. 把 4 张项目导出的正式图 + 3 张上传的顺序图，统一收集到 _temp/report/img/figN.ext（ASCII 文件名）
 *   2. 把 3 张上传的图归档到 docs/diagrams/exports/，编号 09~11，纳入项目图集
 * 运行：node tools/_prep-report-assets.js
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const OUT = path.join(ROOT, 'docs', 'diagrams', 'exports');
const IMG = path.join(ROOT, '_temp', 'report', 'img');
fs.mkdirSync(IMG, { recursive: true });

// 上传图的 harness 保存路径（ASCII，可安全传给 PowerShell/Word）
const ATT = 'C:\\Users\\TR\\.dsh\\attachments\\v1\\objects';
const uploaded = [
  { src: path.join(ATT, 'c2', 'c2f61b59c4029485891671d19b611e13e83516f7fd702d9b058db5c17307452b'), name: '09-顺序图-学情周报与家校协同' },
  { src: path.join(ATT, '30', '305e2bf9dcde1af85c0ddb17a87deed4b90a23a3892564f80f793e894b1ded73'), name: '10-顺序图-登录与成绩查询' },
  { src: path.join(ATT, '62', '62e2db9e145189b018c3e2a9bd50dbf4792f0d0c02a556c296ef1b14abc392fa'), name: '11-顺序图-教师端班级管理' },
];
const proj = [
  { src: path.join(OUT, '05-类图.png'), name: '05-类图' },
  { src: path.join(OUT, '06-顺序图-拍照录题.png'), name: '06-顺序图-拍照录题' },
  { src: path.join(OUT, '07-顺序图-智能组卷.png'), name: '07-顺序图-智能组卷' },
  { src: path.join(OUT, '08-顺序图-注册登录.png'), name: '08-顺序图-注册登录' },
];

const plan = [];
// 论文顺序：类图=fig1，项目顺序图=fig2~4，上传图=fig5~7
plan.push({ ...proj[0], fig: 'fig1' });
plan.push({ ...proj[1], fig: 'fig2' });
plan.push({ ...proj[2], fig: 'fig3' });
plan.push({ ...proj[3], fig: 'fig4' });
uploaded.forEach((u, i) => plan.push({ ...u, fig: 'fig' + (5 + i), uploaded: true }));

for (const p of plan) {
  if (!fs.existsSync(p.src)) {
    console.log('  ! 源文件不存在: ' + p.src);
    continue;
  }
  const ext = p.uploaded ? '.jpg' : '.png';
  const dst = path.join(IMG, p.fig + ext);
  fs.copyFileSync(p.src, dst);
  const kb = Math.round(fs.statSync(dst).size / 1024);
  console.log(`  ${p.fig}${ext.padEnd(5)} <- ${path.basename(p.src)}  (${kb} KB)`);
  // 上传图归档进项目图集
  if (p.uploaded) {
    const arch = path.join(OUT, p.name + '.jpg');
    fs.copyFileSync(p.src, arch);
    console.log(`        归档 -> docs/diagrams/exports/${p.name}.jpg`);
  }
}
console.log('\n完成，图片素材目录：' + IMG);
