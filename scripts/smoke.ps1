# Smoke test du client : lance `runClientGameTest` (src/gametest) sans jamais rester bloque par la boite de
# dialogue de crash de Fabric, qui garde la JVM en vie. Sur crash ou depassement du delai, seul l'arbre des
# process lance ici est tue. Log, captures et rapports de crash sont archives dans build/smoke/<nom>.
# usage : scripts/smoke.ps1 [-Name standard] [-Sodium] [-SodiumVersion mc26.2-0.9.4-fabric] [-Vfp] [-Baritone] [-TimeoutSec 600]
# -SodiumVersion implique -Sodium et ne change que le runtime, la compilation reste sur le pin du catalogue.
# code de sortie : 0 vert, 1 rouge, 2 delai depasse
param([string]$Name = "standard", [switch]$Sodium, [string]$SodiumVersion = "", [switch]$Vfp, [switch]$Baritone, [int]$TimeoutSec = 600)

$root = Split-Path -Parent $PSScriptRoot
$ev = Join-Path $root "build\smoke\$Name"
$log = Join-Path $ev "gradle.log"
New-Item -ItemType Directory -Force $ev | Out-Null
Remove-Item $log, "$log.err" -ErrorAction SilentlyContinue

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
$null = $p.Handle   # sans handle ouvert, ExitCode reste $null avec gradlew.bat et le verdict tomberait a tort a 1
$deadline = (Get-Date).AddSeconds($TimeoutSec); $verdict = $null
while (-not $p.HasExited) {
    Start-Sleep -Seconds 3
    if ((Get-Content $log -Raw -ErrorAction SilentlyContinue) -match "Minecraft has crashed|A mod crashed on startup|Client gametests failed") { $verdict = 1; Start-Sleep -Seconds 4; break }
    if ((Get-Date) -gt $deadline) { $verdict = 2; break }
}
if ($null -ne $verdict) { Stop-Tree $p.Id }
else { $p.WaitForExit(); $verdict = $(if ($p.ExitCode -eq 0) { 0 } else { 1 }) }

$run = Join-Path $root "build\run\clientGameTest"
Copy-Item (Join-Path $run "logs\latest.log") $ev -ErrorAction SilentlyContinue
Copy-Item (Join-Path $run "screenshots\*.png") $ev -ErrorAction SilentlyContinue
Copy-Item (Join-Path $run "crash-reports\*") $ev -ErrorAction SilentlyContinue
"verdict=$verdict (0 vert, 1 rouge, 2 delai) : $ev" | Tee-Object -FilePath (Join-Path $ev "verdict.txt")
exit $verdict
