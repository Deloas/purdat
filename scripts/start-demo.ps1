# One-click local demo bring-up for Purdat DB Rehearsal.
#
# What it does, in order:
#   1. Check Docker CLI/Engine and JDK >= 21 (and Maven).
#   2. Ensure slice-src (13306) exists/running+filled; recreate via setup-source.ps1 if missing.
#   3. Ensure rehearsal-meta (13307) exists/running; create it with the README docker run if missing.
#   4. Ensure named volumes slice-clone-stage (CLONE direct write) and rh-warm-datadir (LOGICAL template).
#   5. If :18080 already serves /api/target, reuse the running backend; otherwise launch
#      "mvn -o spring-boot:run" detached with logs under logs/start-demo/ and wait for readiness.
#   6. Print the URL and open the default browser unless -NoBrowser.
#
# The script is idempotent and safe to re-run. It never touches real business databases:
# only the two sanctioned dev containers and named volumes from README sections 1.1/1.2.
#
# NOTE: keep this file ASCII-only; Windows PowerShell 5 reads BOM-less .ps1 as ANSI.

param(
    [switch]$NoBrowser,
    # Re-run setup-source.ps1 even when slice-src exists (TRUNCATE + refill 100k rows).
    [switch]$RefreshSource,
    # Use online Maven (drop -o) for first-machine dependency downloads.
    [switch]$Online,
    # Skip the rh-warm-datadir template check (CLONE is the default path).
    [switch]$SkipWarm,
    [int]$Port = 18080
)

$ErrorActionPreference = "Continue"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectDir = Split-Path -Parent $scriptDir
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logDir = Join-Path $ProjectDir "logs\start-demo"
New-Item -ItemType Directory -Force $logDir | Out-Null
$transcript = Join-Path $logDir "transcript-$stamp.txt"
try { Start-Transcript -Path $transcript -Append | Out-Null } catch { }

function Write-Step([string]$m) { Write-Host ""; Write-Host "[start-demo] ==> $m" -ForegroundColor Cyan }
function Write-Ok([string]$m)   { Write-Host "[start-demo] OK: $m" -ForegroundColor Green }
function Write-Warn2([string]$m) { Write-Host "[start-demo] WARN: $m" -ForegroundColor Yellow }
function Die([string]$m) {
    Write-Host ""
    Write-Host "[start-demo] FATAL: $m" -ForegroundColor Red
    Write-Host "[start-demo] Transcript: $transcript" -ForegroundColor Red
    try { Stop-Transcript | Out-Null } catch { }
    exit 1
}

function Test-ContainerExists([string]$name) {
    $v = docker ps -a --filter "name=^/$name$" --format "{{.Names}}" 2>$null
    return ("$v".Trim() -eq $name)
}

function Test-ContainerRunning([string]$name) {
    $v = docker inspect -f "{{.State.Running}}" $name 2>$null | Out-String
    return ($v.Trim() -eq "true")
}

function Wait-MysqlPing([string]$container, [string]$password, [int]$timeoutSec) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $ping = docker exec $container mysqladmin ping -uroot "-p$password" 2>&1 | Out-String
        if ($LASTEXITCODE -eq 0 -and $ping -match "alive") { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Test-BackendUp {
    try {
        $r = Invoke-WebRequest -UseBasicParsing -Uri "http://localhost:$Port/api/target" -TimeoutSec 3
        return ($r.StatusCode -eq 200)
    } catch {
        return $false
    }
}

# ---------------------------------------------------------------- 1. prerequisites
Write-Step "Checking Docker ..."
$dockerCmd = Get-Command docker -ErrorAction SilentlyContinue
if (-not $dockerCmd) { Die "Docker CLI not found on PATH. Install Docker Desktop and start the Engine." }
$serverVersion = docker info --format "{{.ServerVersion}}" 2>$null | Out-String
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($serverVersion)) {
    Die "Docker Engine is not reachable. Start Docker Desktop (or the docker daemon) and re-run."
}
Write-Ok "Docker Engine $($serverVersion.Trim())"

Write-Step "Checking JDK >= 21 ..."
$javaExe = $null
if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    $javaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
} else {
    $onPath = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($onPath) { $javaExe = $onPath.Source }
}
if (-not $javaExe) {
    Die "java not found. Install JDK 21+ and set JAVA_HOME or put java on PATH."
}
$versionLine = (& $javaExe -version 2>&1 | Select-Object -First 1 | Out-String)
$major = 0
if ($versionLine -match 'version "(\d+)(\.(\d+))?') {
    $first = [int]$Matches[1]
    if ($first -eq 1 -and $Matches[3]) { $major = [int]$Matches[3] } else { $major = $first }
}
if ($major -lt 21) { Die "JDK 21+ required, found: $($versionLine.Trim())" }
Write-Ok "Java $major ($javaExe)"
# Make sure the Maven child process uses the same JDK even when JAVA_HOME was unset.
$derivedHome = Split-Path -Parent (Split-Path -Parent $javaExe)
if (Test-Path (Join-Path $derivedHome "bin\java.exe")) {
    if (-not $env:JAVA_HOME) { $env:JAVA_HOME = $derivedHome }
    $env:PATH = "$derivedHome\bin;$env:PATH"
}

$mvnCmd = Get-Command mvn.cmd -ErrorAction SilentlyContinue
if (-not $mvnCmd) { $mvnCmd = Get-Command mvn -ErrorAction SilentlyContinue }
if (-not $mvnCmd) { Die "Maven not found (mvn.cmd). Install Maven 3.9+ or run from a shell that has it on PATH." }
Write-Ok "Maven: $($mvnCmd.Source)"

# ---------------------------------------------------------------- 2. slice-src
Write-Step "Ensuring slice-src container (port 13306, 100k rows) ..."
$setupSource = Join-Path $scriptDir "setup-source.ps1"
if (Test-ContainerExists "slice-src") {
    if (-not (Test-ContainerRunning "slice-src")) {
        Write-Host "slice-src exists but stopped; starting ..."
        docker start slice-src | Out-Null
    }
    if (-not (Wait-MysqlPing "slice-src" "exp" 120)) { Die "slice-src MySQL not alive within 120s" }
    $rowsRaw = docker exec slice-src mysql -uroot "-pexp" -N -e "SELECT COUNT(*) FROM exp3.orders;" 2>$null | Out-String
    $rowsText = $rowsRaw.Trim()
    $rows = 0
    [void][int]::TryParse(($rowsText -split "`n")[0].Trim(), [ref]$rows)
    if ($RefreshSource -or $rows -lt 100000) {
        if ($RefreshSource) { Write-Host "-RefreshSource set; re-running setup-source.ps1 (TRUNCATE + refill)." }
        else { Write-Warn2 "exp3.orders row count is '$rowsText' (expected >= 100000); running setup-source.ps1 to fill." }
        & powershell -NoProfile -ExecutionPolicy Bypass -File $setupSource
        if ($LASTEXITCODE -ne 0) { Die "setup-source.ps1 failed (exit $LASTEXITCODE)." }
    } else {
        Write-Ok "slice-src running; exp3.orders rows = $rows"
    }
} else {
    Write-Host "slice-src missing; running setup-source.ps1 (creates volumes + container + 100k rows) ..."
    & powershell -NoProfile -ExecutionPolicy Bypass -File $setupSource
    if ($LASTEXITCODE -ne 0) { Die "setup-source.ps1 failed (exit $LASTEXITCODE)." }
    Write-Ok "slice-src created and filled"
}

# ---------------------------------------------------------------- 3. rehearsal-meta
Write-Step "Ensuring rehearsal-meta container (port 13307) ..."
if (Test-ContainerExists "rehearsal-meta") {
    if (-not (Test-ContainerRunning "rehearsal-meta")) {
        Write-Host "rehearsal-meta exists but stopped; starting ..."
        docker start rehearsal-meta | Out-Null
    }
} else {
    Write-Host "rehearsal-meta missing; creating with README section 1.2 docker run ..."
    docker run -d --name rehearsal-meta -p 13307:3306 -e MYSQL_ROOT_PASSWORD=meta mysql:8.0 | Out-Null
    if ($LASTEXITCODE -ne 0) { Die "docker run rehearsal-meta failed (exit $LASTEXITCODE)." }
}
if (-not (Wait-MysqlPing "rehearsal-meta" "meta" 120)) { Die "rehearsal-meta MySQL not alive within 120s" }
Write-Ok "rehearsal-meta alive (Flyway migrates rehearsal schema on backend first start)"

# ---------------------------------------------------------------- 4. volumes
Write-Step "Ensuring named volumes (clone stage + warm template) ..."
docker volume create slice-clone-stage | Out-Null
if ($LASTEXITCODE -ne 0) { Die "docker volume create slice-clone-stage failed" }
Write-Ok "slice-clone-stage ready"
if (-not $SkipWarm) {
    docker volume inspect rh-warm-datadir 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) {
        Write-Ok "rh-warm-datadir exists (app validates its marker on first LOGICAL run)"
    } else {
        Write-Host "rh-warm-datadir missing; running setup-warm-datadir.ps1 (one-time clean datadir init) ..."
        & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $scriptDir "setup-warm-datadir.ps1")
        if ($LASTEXITCODE -ne 0) { Die "setup-warm-datadir.ps1 failed (exit $LASTEXITCODE)." }
    }
}

# ---------------------------------------------------------------- 5. backend
Write-Step "Checking backend on port $Port ..."
$listening = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if (Test-BackendUp) {
    Write-Ok "Backend already serving http://localhost:$Port/api/target; reusing it."
} elseif ($listening) {
    Die "Port $Port is held by a listening process that does not answer /api/target with 200. Stop it or pass another -Port."
} else {
    $outLog = Join-Path $logDir "backend-$stamp.out.log"
    $errLog = Join-Path $logDir "backend-$stamp.err.log"
    $mvnArgs = @()
    if (-not $Online) { $mvnArgs += "-o" }
    $mvnArgs += "spring-boot:run"
    Write-Host "Launching: $($mvnCmd.Source) $($mvnArgs -join ' ')"
    Write-Host "Working dir: $ProjectDir"
    Write-Host "stdout -> $outLog"
    Write-Host "stderr -> $errLog"
    $proc = Start-Process -FilePath $mvnCmd.Source -ArgumentList $mvnArgs `
        -WorkingDirectory $ProjectDir -RedirectStandardOutput $outLog -RedirectStandardError $errLog `
        -WindowStyle Hidden -PassThru
    Write-Host "Maven launcher pid = $($proc.Id); waiting for http://localhost:$Port/api/target (up to 240s) ..."

    $deadline = (Get-Date).AddSeconds(240)
    $up = $false
    while ((Get-Date) -lt $deadline) {
        if (Test-BackendUp) { $up = $true; break }
        if ($proc.HasExited) {
            Write-Host "----- last 40 stdout lines -----"
            if (Test-Path $outLog) { Get-Content $outLog -Tail 40 | ForEach-Object { Write-Host $_ } }
            Write-Host "----- last 40 stderr lines -----"
            if (Test-Path $errLog) { Get-Content $errLog -Tail 40 | ForEach-Object { Write-Host $_ } }
            Die "Backend launcher exited early (code $($proc.ExitCode)). See logs above."
        }
        Start-Sleep -Seconds 2
        Write-Host "." -NoNewline
    }
    Write-Host ""
    if (-not $up) {
        if (Test-Path $outLog) { Get-Content $outLog -Tail 60 | ForEach-Object { Write-Host $_ } }
        Die "Backend did not become ready within 240s. Log: $outLog / $errLog"
    }
    Write-Ok "Backend is up (pid $($proc.Id))"
}

# ---------------------------------------------------------------- 6. done
$target = $null
try { $target = (Invoke-RestMethod -UseBasicParsing -Uri "http://localhost:$Port/api/target" -TimeoutSec 5) } catch { }
if ($target) {
    $ver = $target.version
    if (-not $ver) { $ver = $target.mysqlVersion }
    if ($ver) { Write-Ok "Target source reachable, MySQL version: $ver" }
    else { Write-Ok "Target source reachable (/api/target 200)" }
}

$url = "http://localhost:$Port/"
Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
Write-Host " DB Rehearsal is ready." -ForegroundColor Green
Write-Host " Open in your browser: $url" -ForegroundColor Green
Write-Host " Report page pattern:  http://localhost:$Port/runs/<runCode>"
Write-Host " Logs / transcript:    $logDir"
Write-Host " Stop backend:         stop the java process listening on $Port"
Write-Host "============================================================" -ForegroundColor Green
Write-Host ""

if (-not $NoBrowser) {
    try { Start-Process $url | Out-Null; Write-Ok "Browser launch requested." }
    catch { Write-Warn2 "Could not auto-open browser; open $url manually." }
}

try { Stop-Transcript | Out-Null } catch { }
exit 0
