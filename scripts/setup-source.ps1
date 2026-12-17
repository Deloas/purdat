# VS-1 source container slice-src setup (spec section 5.1)
# mysql:8.0 + experiments/exp3_setup.sql + exp3_fill.sql + CALL exp3_fill(100000)
# Idempotent: reuse existing container; fill procedure truncates and reloads.
# NOTE: keep this file ASCII-only; Windows PowerShell 5 reads BOM-less .ps1 as ANSI.

param(
    [string]$ContainerName = "slice-src",
    [int]$HostPort = 13306,
    [string]$RootPassword = "exp",
    [int]$Rows = 100000,
    [string]$Image = "mysql:8.0"
)

$ErrorActionPreference = "Continue"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectDir = Split-Path -Parent $scriptDir
$workspaceDir = Split-Path -Parent $projectDir
$expDir = Join-Path $workspaceDir "experiments"

$existing = docker ps -a --filter "name=^/$ContainerName$" --format "{{.Names}}"
if ($existing -ne $ContainerName) {
    Write-Host "[setup-source] starting $ContainerName on port $HostPort ..."
    docker run -d --name $ContainerName -p "${HostPort}:3306" `
        -e MYSQL_ROOT_PASSWORD=$RootPassword $Image `
        --innodb-buffer-pool-size=536870912 | Out-Null
} else {
    $running = docker inspect -f "{{.State.Running}}" $ContainerName
    if ($running -ne "true") { docker start $ContainerName | Out-Null }
    Write-Host "[setup-source] container $ContainerName already exists, reusing it"
}

Write-Host "[setup-source] waiting for MySQL ready ..."
$ready = $false
$deadline = (Get-Date).AddSeconds(120)
while ((Get-Date) -lt $deadline) {
    $ping = docker exec $ContainerName mysqladmin ping -uroot "-p$RootPassword" 2>&1 | Out-String
    if ($LASTEXITCODE -eq 0 -and $ping -match "alive") { $ready = $true; break }
    Start-Sleep -Seconds 2
}
if (-not $ready) { throw "MySQL in $ContainerName not ready within 120s" }
Write-Host "[setup-source] MySQL is alive"

docker cp (Join-Path $expDir "exp3_setup.sql") "${ContainerName}:/tmp/exp3_setup.sql"
docker cp (Join-Path $expDir "exp3_fill.sql") "${ContainerName}:/tmp/exp3_fill.sql"
if ($LASTEXITCODE -ne 0) { throw "docker cp failed" }

Write-Host "[setup-source] loading schema + fill procedure ..."
docker exec $ContainerName sh -c "mysql -uroot -p$RootPassword < /tmp/exp3_setup.sql && mysql -uroot -p$RootPassword < /tmp/exp3_fill.sql" 2>&1 |
    Where-Object { $_ -notmatch "Using a password on the command line" } |
    ForEach-Object { Write-Host $_ }

Write-Host "[setup-source] filling $Rows rows ..."
docker exec $ContainerName mysql -uroot "-p$RootPassword" -e "CALL exp3.exp3_fill($Rows); SELECT COUNT(*) AS orders_rows FROM exp3.orders;" 2>&1 |
    Where-Object { $_ -notmatch "Using a password on the command line" } |
    ForEach-Object { Write-Host $_ }

if ($LASTEXITCODE -ne 0) { throw "fill failed" }
Write-Host "[setup-source] done."
