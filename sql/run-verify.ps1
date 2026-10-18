<#
  数据库一键验证（Windows PowerShell 5.1 / PowerShell 7 均可）

  做什么：
    1. 新建一个专用的验证库（默认 study_plan_verify；若已存在会先删除再重建）
    2. 依次执行 schema.sql → catalog.sql → seed.sql → verify.sql
    3. 把全部输出（含报错）写入 sql\verify-output.txt，把这个文件内容贴回给 Claude

  不会动你的正式库 study_plan。

  用法（在项目根目录打开 PowerShell）：
    powershell -ExecutionPolicy Bypass -File .\sql\run-verify.ps1
  可选参数：
    -DbUser root  -DbHost 127.0.0.1  -DbPort 3306  -Database study_plan_verify
    -MysqlExe "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
#>
param(
  [string]$DbUser   = 'root',
  [string]$DbHost   = '127.0.0.1',
  [int]   $DbPort   = 3306,
  [string]$Database = 'study_plan_verify',
  [string]$MysqlExe = ''
)

$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$out  = Join-Path $here 'verify-output.txt'

# 安全阀：只允许操作以 _verify 结尾的库，防止误删正式库
if ($Database -notmatch '_verify$') {
  Write-Host "为防止误删数据，-Database 必须以 _verify 结尾（当前：$Database）。" -ForegroundColor Red
  exit 1
}

# 找 mysql.exe：参数 > PATH > 默认安装目录
if (-not $MysqlExe) {
  $cmd = Get-Command mysql.exe -ErrorAction SilentlyContinue
  if ($cmd) { $MysqlExe = $cmd.Source }
}
if (-not $MysqlExe) {
  $found = Get-ChildItem 'C:\Program Files\MySQL' -Recurse -Filter mysql.exe -ErrorAction SilentlyContinue |
           Where-Object { $_.FullName -match '\\bin\\mysql\.exe$' } | Select-Object -First 1
  if ($found) { $MysqlExe = $found.FullName }
}
if (-not $MysqlExe -or -not (Test-Path $MysqlExe)) {
  Write-Host '找不到 mysql.exe。请用 -MysqlExe 指定完整路径，例如：' -ForegroundColor Red
  Write-Host '  -MysqlExe "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"'
  exit 1
}

foreach ($f in 'schema.sql', 'catalog.sql', 'seed.sql', 'verify.sql') {
  if (-not (Test-Path (Join-Path $here $f))) { Write-Host "缺少文件 sql\$f" -ForegroundColor Red; exit 1 }
}

$utf8 = New-Object System.Text.UTF8Encoding($false)

# 密码：隐藏输入，写入一个临时的 MySQL 选项文件（脚本结束即删除），不出现在命令行或输出里
# 非交互运行时可用环境变量 VERIFY_MYSQL_PWD 传入密码（只在当前进程有效）
if ($env:VERIFY_MYSQL_PWD) {
  $plain = $env:VERIFY_MYSQL_PWD
  Remove-Item Env:VERIFY_MYSQL_PWD
} else {
  $sec = Read-Host "MySQL 用户 $DbUser 的密码" -AsSecureString
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
  $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
}
# 放在脚本目录（纯英文路径），避免用户名含中文时 mysql.exe 读不到临时目录
$cnf = Join-Path $here '.verify-tmp.cnf'
$escaped = $plain.Replace('\', '\\').Replace('"', '\"')
[IO.File]::WriteAllText($cnf, "[client]`r`npassword=`"$escaped`"`r`n", $utf8)
$plain = $null; $escaped = $null
[IO.File]::WriteAllText($out, '', $utf8)
function Log([string]$text) { [IO.File]::AppendAllText($out, $text + "`r`n", $utf8) }

function Run-Mysql([string]$title, [string]$argsLine, [string]$inputFile) {
  Log ''
  Log ('=' * 78)
  Log "== $title"
  Log ('=' * 78)
  $o = [IO.Path]::GetTempFileName(); $e = [IO.Path]::GetTempFileName()
  $p = @{ FilePath = $MysqlExe; ArgumentList = $argsLine; NoNewWindow = $true; Wait = $true; PassThru = $true
          RedirectStandardOutput = $o; RedirectStandardError = $e }
  if ($inputFile) { $p.RedirectStandardInput = $inputFile }
  $proc = Start-Process @p
  $stdout = [IO.File]::ReadAllText($o, [Text.Encoding]::UTF8)
  $stderr = [IO.File]::ReadAllText($e, [Text.Encoding]::UTF8)
  Remove-Item $o, $e -ErrorAction SilentlyContinue
  if ($stdout) { Log $stdout.TrimEnd() }
  if ($stderr) { Log '--- 错误输出 (stderr) ---'; Log $stderr.TrimEnd() }
  Log "--- 退出码：$($proc.ExitCode)"
  return $proc.ExitCode
}

try {
  # --defaults-extra-file 必须是第一个参数
  $common = "--defaults-extra-file=`"$cnf`" -h $DbHost -P $DbPort -u $DbUser --default-character-set=utf8mb4"
  Log "数据库验证输出  $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')"
  Log "mysql.exe: $MysqlExe"
  Log ((& $MysqlExe --version) 2>&1 | Out-String).Trim()

  $rc = Run-Mysql "1/4 重建验证库 $Database" "$common -e `"DROP DATABASE IF EXISTS $Database; CREATE DATABASE $Database DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;`"" $null
  if ($rc -ne 0) { throw '无法连接 MySQL 或无建库权限，详见 verify-output.txt' }

  Run-Mysql '2/4 执行 schema.sql' "$common --force $Database" (Join-Path $here 'schema.sql') | Out-Null
  Run-Mysql '3/4 执行 catalog.sql' "$common --force $Database" (Join-Path $here 'catalog.sql') | Out-Null
  Run-Mysql '3/4 执行 seed.sql'   "$common --force $Database" (Join-Path $here 'seed.sql')   | Out-Null
  Run-Mysql '4/4 执行 verify.sql' "$common --force --table $Database" (Join-Path $here 'verify.sql') | Out-Null

  Write-Host ''
  Write-Host "完成。请打开 $out ，把全部内容贴回给 Claude。" -ForegroundColor Green
}
catch {
  Write-Host $_ -ForegroundColor Red
  Write-Host "请把 $out 的内容贴回给 Claude。" -ForegroundColor Yellow
}
finally {
  Remove-Item $cnf -ErrorAction SilentlyContinue
}
