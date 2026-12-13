# Client smoke test: runs `runClientGameTest` (src/gametest) without ever getting stuck on Fabric's crash dialog,
# which keeps the JVM alive. On a crash or a timeout, only the process tree started here is killed. The log,
# screenshots and crash reports are archived in build/smoke/<name>.
# usage: scripts/smoke.ps1 [-Name standard] [-Sodium] [-SodiumVersion mc26.2-0.9.4-fabric] [-Vfp] [-Baritone] [-TimeoutSec 600]
# -SodiumVersion implies -Sodium and only changes the runtime; compilation stays on the catalog pin.
# exit code: 0 green, 1 red, 2 timeout
param([string]$Name = "standard", [switch]$Sodium, [string]$SodiumVersion = "", [switch]$Vfp, [switch]$Baritone, [int]$TimeoutSec = 600)

$root = Split-Path -Parent $PSScriptRoot
$ev = Join-Path $root "build\smoke\$Name"
$log = Join-Path $ev "gradle.log"
New-Item -ItemType Directory -Force $ev | Out-Null
Remove-Item (Join-Path $ev "*") -Recurse -ErrorAction SilentlyContinue   # no evidence left over from an earlier run
$started = Get-Date

$gradleArgs = @("runClientGameTest", "--no-daemon")
if ($SodiumVersion) { $gradleArgs += "-Psmoke.sodium=$SodiumVersion" } elseif ($Sodium) { $gradleArgs += "-Psmoke.sodium" }
if ($Vfp) { $gradleArgs += "-Psmoke.vfp" }
if ($Baritone) { $gradleArgs += "-Psmoke.baritone" }

function Stop-Tree([int]$ProcessId) {
    Get-CimInstance Win32_Process -Filter "ParentProcessId=$ProcessId" | ForEach-Object { Stop-Tree $_.ProcessId }
    Stop-Process -Id $ProcessId -Force -ErrorAction SilentlyContinue
}

$p = Start-Process -FilePath (Join-Path $root "gradlew.bat") -ArgumentList $gradleArgs -WorkingDirectory $root `
     -RedirectStandardOutput $log -RedirectStandardError "$log.err" -PassThru -WindowStyle Hidden
$null = $p.Handle   # without an open handle, ExitCode stays $null with gradlew.bat and the verdict would wrongly fall to 1
$deadline = (Get-Date).AddSeconds($TimeoutSec); $verdict = $null
while (-not $p.HasExited) {
    Start-Sleep -Seconds 3
    if ((Get-Content $log -Raw -ErrorAction SilentlyContinue) -match "Minecraft has crashed|A mod crashed on startup|Client gametests failed") { $verdict = 1; Start-Sleep -Seconds 4; break }
    if ((Get-Date) -gt $deadline) { $verdict = 2; break }
}
if ($null -ne $verdict) { Stop-Tree $p.Id }
else { $p.WaitForExit(); $verdict = $(if ($p.ExitCode -eq 0) { 0 } else { 1 }) }

$run = Join-Path $root "build\run\clientGameTest"
# only what this run wrote: the run folder keeps screenshots and crash reports of earlier runs
Get-ChildItem (Join-Path $run "logs\latest.log"), (Join-Path $run "screenshots\*.png"), (Join-Path $run "crash-reports\*") -File -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTime -ge $started } | Copy-Item -Destination $ev -ErrorAction SilentlyContinue
"verdict=$verdict (0 green, 1 red, 2 timeout) : $ev" | Tee-Object -FilePath (Join-Path $ev "verdict.txt")
exit $verdict
