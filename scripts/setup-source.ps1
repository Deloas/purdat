# Source container slice-src setup for the rehearsal target schema.
# Loads exp3_setup.sql + exp3_fill.sql and calls exp3_fill(100000).
# Idempotent: reuse existing container; fill procedure truncates and reloads.
# The datadir lives on named volume slice-src-data; a second named volume
# slice-clone-stage is mounted at /clone-target so CLONE LOCAL writes directly
# into a Docker volume (no Windows-host docker cp relay).
# NOTE: keep this file ASCII-only; Windows PowerShell 5 reads BOM-less .ps1 as ANSI.

param(
    [string]$ContainerName = "slice-src",
    [int]$HostPort = 13306,
    [string]$RootPassword = "exp",
    [int]$Rows = 100000,
    [string]$Image = "mysql:8.0",
    [string]$DataVolume = "slice-src-data",
    [string]$CloneStageVolume = "slice-clone-stage",
    [string]$CloneTargetMount = "/clone-target"
)

$ErrorActionPreference = "Continue"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectDir = Split-Path -Parent $scriptDir
$workspaceDir = Split-Path -Parent $projectDir
# Public clones ship the demo schema under scripts/sql. The sibling experiments/
# directory in the author's workspace remains a local-development fallback.
$sqlDir = Join-Path $scriptDir "sql"
if (-not (Test-Path (Join-Path $sqlDir "exp3_setup.sql"))) {
    $expDir = Join-Path $workspaceDir "experiments"
    if (Test-Path (Join-Path $expDir "exp3_setup.sql")) { $sqlDir = $expDir }
}

$existing = docker ps -a --filter "name=^/$ContainerName$" --format "{{.Names}}"
if ($existing -ne $ContainerName) {
    Write-Host "[setup-source] creating volumes $DataVolume, $CloneStageVolume ..."
    docker volume create $DataVolume | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker volume create $DataVolume failed" }
    docker volume create $CloneStageVolume | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker volume create $CloneStageVolume failed" }

    Write-Host "[setup-source] starting $ContainerName on port $HostPort ..."
    docker run -d --name $ContainerName -p "${HostPort}:3306" `
        -e MYSQL_ROOT_PASSWORD=$RootPassword `
        -v "${DataVolume}:/var/lib/mysql" `
        -v "${CloneStageVolume}:${CloneTargetMount}" `
        $Image `
        --innodb-buffer-pool-size=536870912 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker run $ContainerName failed" }
} else {
    $running = docker inspect -f "{{.State.Running}}" $ContainerName
    if ($running -ne "true") { docker start $ContainerName | Out-Null }
    Write-Host "[setup-source] container $ContainerName already exists, reusing it"

    # Warn (do not recreate) if the clone-stage mount is missing:
    # the app detects this and auto-falls-back to LOGICAL.
    $mounts = docker inspect -f "{{range .Mounts}}{{.Name}}:{{.Destination}} {{end}}" $ContainerName
    if ($mounts -notmatch [regex]::Escape($CloneTargetMount)) {
        Write-Warning "[setup-source] $ContainerName has no mount at $CloneTargetMount (expected volume $CloneStageVolume). The CLONE direct-volume path will fall back to LOGICAL. Recreate the container with the updated script to enable it."
    }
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

# Ensure the clone-stage mount root is writable by mysqld uid 999 (empty named
# volume roots are root-owned). Idempotent metadata-only chown.
docker exec -u root $ContainerName chown 999:999 $CloneTargetMount 2>$null | Out-Null

$setupSql = Join-Path $sqlDir "exp3_setup.sql"
$fillSql = Join-Path $sqlDir "exp3_fill.sql"
if (-not ((Test-Path $setupSql) -and (Test-Path $fillSql))) {
    throw "exp3_setup.sql / exp3_fill.sql not found in $sqlDir"
}
docker cp $setupSql "${ContainerName}:/tmp/exp3_setup.sql"
docker cp $fillSql "${ContainerName}:/tmp/exp3_fill.sql"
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
