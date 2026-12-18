# VS-6 warm datadir template setup for the LOGICAL fallback path.
#
# Pre-initializes a CLEAN mysql:8.0 system datadir into named volume
# rh-warm-datadir (root password must match app.clone.root-password, default
# "rh"). At run time DockerCloneProvisioner copies this volume into a
# per-run volume inside the Docker VM (volume-to-volume cp, no Windows host
# relay) and starts mysqld on the already-initialized datadir, removing the
# ~25s mysqld --initialize cold-start tax (measured warm start ~2.4s class).
#
# The business schema is NOT part of the template: every LOGICAL run still
# clones fresh data from slice-src via LogicalCloner and verifies
# COUNT/CHECKSUM, so a stale template can never seed stale business rows.
#
# The Java app adopts this marker-less datadir on first use and writes its
# own .rh-warm-template.properties marker (image id + password hash); it
# rebuilds the volume automatically if the image or password changes.
#
# Idempotent: skips when the volume already contains mysql.ibd; pass -Force
# to discard and rebuild. NOTE: keep this file ASCII-only; Windows
# PowerShell 5 reads BOM-less .ps1 as ANSI.

param(
    [string]$Volume = "rh-warm-datadir",
    [string]$InitContainer = "rh-warm-init",
    [string]$RootPassword = "rh",
    [string]$Image = "mysql:8.0",
    [switch]$Force
)

# Native docker/mysql emit benign warnings on stderr; PS5 with "Stop" would
# turn those into terminating NativeCommandErrors. Follow setup-source.ps1:
# Continue + explicit $LASTEXITCODE checks.
$ErrorActionPreference = "Continue"

if ($Force) {
    Write-Host "[setup-warm] -Force: removing $InitContainer and volume $Volume ..."
    docker rm -f $InitContainer 2>$null | Out-Null
    docker volume rm -f $Volume 2>$null | Out-Null
}

# An initialized template has mysql.ibd at the datadir root. A helper
# container auto-creates the named volume when it does not exist yet.
$probe = docker run --rm -v "${Volume}:/t" $Image sh -c "test -f /t/mysql.ibd && echo WARM_OK" 2>$null
if (($probe -join "`n") -match "WARM_OK") {
    Write-Host "[setup-warm] volume $Volume already contains an initialized datadir; nothing to do."
    Write-Host "[setup-warm] (pass -Force to rebuild)"
    exit 0
}

Write-Host "[setup-warm] creating volume $Volume ..."
docker volume create $Volume | Out-Null
if ($LASTEXITCODE -ne 0) { throw "docker volume create $Volume failed" }

Write-Host "[setup-warm] starting one-shot init container $InitContainer ..."
docker rm -f $InitContainer 2>$null | Out-Null
docker run -d --name $InitContainer `
    -e MYSQL_ROOT_PASSWORD=$RootPassword `
    -v "${Volume}:/var/lib/mysql" `
    $Image `
    --innodb-buffer-pool-size=134217728 | Out-Null
if ($LASTEXITCODE -ne 0) { throw "docker run $InitContainer failed" }

Write-Host "[setup-warm] waiting for initialized MySQL to accept authenticated queries ..."
$ready = $false
$deadline = (Get-Date).AddSeconds(180)
while ((Get-Date) -lt $deadline) {
    # Merge stderr (password warning) into stdout; rely on exit code + marker.
    $out = docker exec $InitContainer mysql -uroot "-p$RootPassword" -N -e "SELECT 'WARM_READY'" 2>&1
    if ($LASTEXITCODE -eq 0 -and (($out | Out-String) -match "WARM_READY")) { $ready = $true; break }
    Start-Sleep -Seconds 2
}
if (-not $ready) {
    docker logs --tail 80 $InitContainer
    docker rm -f $InitContainer 2>$null | Out-Null
    throw "template MySQL in $InitContainer not ready within 180s"
}

# Clean shutdown so the copied datadirs start from a consistent state
# (no InnoDB crash recovery on every run volume).
Write-Host "[setup-warm] stopping $InitContainer cleanly ..."
docker stop -t 60 $InitContainer | Out-Null
docker rm -f $InitContainer | Out-Null

$verify = docker run --rm -v "${Volume}:/t" $Image sh -c "test -f /t/mysql.ibd && test -d /t/mysql && echo WARM_VERIFIED"
if (($verify -join "`n") -notmatch "WARM_VERIFIED") {
    throw "template verification failed: mysql.ibd or mysql/ missing in $Volume"
}

Write-Host "[setup-warm] done. Volume $Volume holds a clean initialized datadir."
Write-Host "[setup-warm] The rehearsal app will adopt it and write its marker on first LOGICAL run."
