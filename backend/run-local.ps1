<#
  本地启动后端（开发模式）

  连本机 MySQL 的 study_plan 库（需先按 sql\README.md 建库导入），启动后：
    接口地址    http://localhost:8080/api/...
    接口文档    http://localhost:8080/swagger-ui.html
    演示账号    学生 13800000001 / 教师 13900000002 / 家长 13700000003，密码均为 Test1234

  开发模式下：验证码直接在接口响应的 devCode 字段返回（代替短信）；
  JWT 密钥每次启动随机生成，所以重启后需要重新登录。

  用法（在 backend 目录）：
    powershell -ExecutionPolicy Bypass -File .\run-local.ps1
  可选参数：-DbUser root  -Port 8080
  若已设置环境变量 DB_PASSWORD / JWT_SECRET 则直接使用。
#>
param(
  [string]$DbUser = 'root',
  [int]$Port = 8080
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
$setJwt = $false
if (-not $env:JWT_SECRET) {
  $bytes = New-Object byte[] 48
  [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
  $env:JWT_SECRET = [Convert]::ToBase64String($bytes)
  $setJwt = $true
}
$env:DB_USERNAME = $DbUser
$env:SERVER_PORT = "$Port"
$env:SMS_EXPOSE_CODE = 'true'

try {
  & .\mvnw.cmd -B spring-boot:run
}
finally {
  if ($setPwd) { Remove-Item Env:DB_PASSWORD -ErrorAction SilentlyContinue }
  if ($setJwt) { Remove-Item Env:JWT_SECRET -ErrorAction SilentlyContinue }
  Remove-Item Env:SMS_EXPOSE_CODE -ErrorAction SilentlyContinue
}
