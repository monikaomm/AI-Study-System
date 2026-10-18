<#
  运行后端全部测试（Windows PowerShell 5.1 / PowerShell 7 均可）

  测试连本机 MySQL 的 study_plan_test 库（不存在会自动创建），每个测试前用 sql\schema.sql + catalog.sql + seed.sql 重建，
  不会动正式库 study_plan。

  用法（在 backend 目录）：
    powershell -ExecutionPolicy Bypass -File .\run-tests.ps1
    powershell -ExecutionPolicy Bypass -File .\run-tests.ps1 -Test AuthApiTest      # 只跑某个测试类
  可选参数：-DbUser root
  若已设置环境变量 DB_PASSWORD 则不再询问密码。
#>
param(
  [string]$DbUser = 'root',
  [string]$Test = ''
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$setPwd = $false
if (-not $env:DB_PASSWORD) {
  $sec = Read-Host "MySQL 用户 $DbUser 的密码" -AsSecureString
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
  $env:DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  $setPwd = $true
}
$env:DB_USERNAME = $DbUser

try {
  $mvnArgs = @('-B', 'test')
  if ($Test) { $mvnArgs += "-Dtest=$Test" }
  & .\mvnw.cmd @mvnArgs
  exit $LASTEXITCODE
}
finally {
  # 只清掉本脚本设置的密码，避免留在当前 PowerShell 会话里
  if ($setPwd) { Remove-Item Env:DB_PASSWORD -ErrorAction SilentlyContinue }
}
