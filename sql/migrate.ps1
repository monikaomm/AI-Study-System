param(
  [Parameter(Mandatory = $true)][ValidatePattern('^[A-Za-z0-9_]+$')][string]$Database,
  [string]$DbHost = '127.0.0.1',
  [int]$Port = 3306,
  [string]$DbUser = 'root',
  [string]$MySqlPath = 'mysql'
)
$ErrorActionPreference = 'Stop'
$previousPassword = $env:MYSQL_PWD
try {
  if ($env:DB_PASSWORD) { $env:MYSQL_PWD = $env:DB_PASSWORD }
  $connection = @('--no-defaults', '--default-character-set=utf8mb4', '--batch', '--skip-column-names', "--host=$DbHost", "--port=$Port", "--user=$DbUser", "--database=$Database")
  function Invoke-MigrationSql([string]$Sql) {
    $result = $Sql | & $MySqlPath @connection
    if ($LASTEXITCODE -ne 0) { throw '数据库迁移执行失败；未记录成功版本，可修复原因后重试。' }
    return $result
  }
  Invoke-MigrationSql 'CREATE TABLE IF NOT EXISTS schema_migration (version VARCHAR(128) PRIMARY KEY, checksum CHAR(64) NOT NULL, applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)' | Out-Null
  foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'migrations') -Filter 'V*.sql' | Sort-Object Name)) {
    if ($file.Name -notmatch '^V[0-9_]+__[a-z_]+\.sql$') { throw "迁移文件名不合法：$($file.Name)" }
    $checksum = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
    $existing = Invoke-MigrationSql "SELECT checksum FROM schema_migration WHERE version='$($file.Name)'"
    if ($existing) {
      if ($existing -ne $checksum) { throw "已执行的迁移被修改：$($file.Name)。请新增迁移，不要改历史文件。" }
      Write-Output "已执行，跳过：$($file.Name)"
      continue
    }
    Invoke-MigrationSql (Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8) | Out-Null
    Invoke-MigrationSql "INSERT INTO schema_migration(version,checksum) VALUES ('$($file.Name)','$checksum')" | Out-Null
    Write-Output "完成：$($file.Name)"
  }
} finally {
  $env:MYSQL_PWD = $previousPassword
}
