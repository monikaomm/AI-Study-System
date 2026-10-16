/**
 * 用参考版覆盖正式图（前 5 个相同编号的文件）。
 * 用 Node 而不是 PowerShell：Node 的 fs 按 UTF-8 读取文件名，不会有 PowerShell 5.1 的 GBK 解码问题。
 * 运行：node tools/use-reference-diagrams.js
 */
const fs = require('fs');
const path = require('path');

const D = path.join(__dirname, '..', 'docs', 'diagrams');
const REF = path.join(D, '_reference');
const GEN = path.join(D, '_script-generated');

if (!fs.existsSync(REF)) throw new Error('找不到参考目录: ' + REF);
fs.mkdirSync(GEN, { recursive: true });

const num = (name) => (name.match(/^(\d+)/) || [])[1];
const refFiles = fs.readdirSync(REF).filter((f) => f.endsWith('.drawio') && num(f));
const official = fs.readdirSync(D).filter((f) => f.endsWith('.drawio') && num(f));

let replaced = 0;
for (const rf of refFiles) {
  const n = num(rf);
  const target = official.find((f) => num(f) === n);
  if (!target) {
    console.log(`  ! 正式图里没有编号 ${n} 的文件（参考版：${rf}）`);
    continue;
  }
  const srcPath = path.join(REF, rf);
  const dstPath = path.join(D, target);
  const same = fs.readFileSync(srcPath).equals(fs.readFileSync(dstPath));
  if (same) {
    console.log(`  = ${n}  已一致，跳过（${target}）`);
    continue;
  }
  // 先把现有（脚本生成的）版本归档，再覆盖
  fs.copyFileSync(dstPath, path.join(GEN, 'script-' + target));
  fs.copyFileSync(srcPath, dstPath);
  const a = fs.statSync(srcPath).size;
  const b = fs.statSync(dstPath).size;
  console.log(`  ✓ ${n}  ${target}  <-  ${rf}   ${b} B（原脚本版已归档）`);
  replaced++;
}
console.log(`\n完成：替换 ${replaced} 个文件，归档在 _script-generated/`);
