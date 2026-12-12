# P3d matrix gate (docs/p3-matrix.md): one cell per (version, check). A red cell = phase not done.
#   admission  the matrix is closed and complete: settings.gradle.kts, platform/versions/*, the bytecode oracle below, pins.sha256 and
#              the class baseline of each version designate exactly the same versions (no half-added version)
#   pins     verifyPins: SHA-256 of the jars of the version's toolchain (platform/versions/<v>/pins.sha256)
#   core     verifyCore (core compiled alone, --release 8, no directive) then coreCheck (run under the game's JDK)
#   build    gradlew :<v>:build (compilation at the version's --release, remapped jar)
#   classes  the jar's classes are exactly those of docs/p3-gate/classes-<v>.txt, all at the version's bytecode level
#   smoke    scripts/smoke-matrix.ps1: menu, packet host, render probe, exit 0 (dedicated Windows desktop, no window on your side)
#   render   the render line is the same on every version and equal to docs/p3-gate/render.txt
#   modules  the two smoke lines "mixins" (every mixin target loads) and "modules" (host capabilities, modules enabled
#            and refused according to their range, no error, the game ticks) are equal to docs/p3-gate/modules-<v>.txt
#   plugins  SHA-256 of the build plugin jars in the Gradle cache = platform/plugins.sha256 (run after a first build)
#   refresh  "Refresh active project" changes no source, and Stonecutter's active version is vcsVersion
#   root     26.2: scripts/gate.ps1 (build, smoke, 1.21.11 fingerprint of the root sources, 1,393 classes)
# usage: scripts/gate-matrix.ps1 [-Versions 1.8.9,1.16.5] [-Only admission,pins,core,build,classes,smoke,render,modules,plugins,refresh,root] [-SmokeWith Sodium,Sodium+Vfp] [-RootSteps build,smoke,fingerprint,classes] [-Accept]
#   -RootSteps  the steps of scripts/gate.ps1 played by the root cell (all by default)
#   -Accept  rewrites the baselines classes-<v>.txt, render.txt and modules-<v>.txt: to be justified in the commit message. Never covers for a wrong bytecode level.
#   A cell not requested by -Only is not evaluated; classes, render and modules then read the jar and the files of the last run.
# exit code: 0 green, 1 red
param(
    [string[]]$Versions = @("1.21.11", "1.20.4", "1.16.5", "1.16.1", "1.8.9"),
    [string[]]$Only = @("admission", "pins", "core", "build", "classes", "smoke", "render", "modules", "plugins", "refresh", "root"),
    [string[]]$SmokeWith = @("Sodium", "Sodium+Vfp"),
    [string[]]$RootSteps = @("build", "smoke", "fingerprint", "classes"),
    [switch]$Accept
)
$ErrorActionPreference = "Stop"
# powershell -File passes "a,b" as a single string: we split it ourselves
$Versions = @($Versions | ForEach-Object { $_ -split ',' }); $Only = @($Only | ForEach-Object { $_ -split ',' }); $SmokeWith = @($SmokeWith | ForEach-Object { $_ -split ',' }); $RootSteps = @($RootSteps | ForEach-Object { $_ -split ',' })
$root = Split-Path -Parent $PSScriptRoot
$platform = Join-Path $root "platform"
$data = Join-Path $root "docs\p3-gate"
$work = Join-Path $platform "build\gate"
$utf8 = New-Object Text.UTF8Encoding($false)
# Expected bytecode level (52 = Java 8, 61 = Java 17, 65 = Java 21). Oracle independent of requiredJava: a --release 21
# set "to make it compile" under 1.8.9 is red here, even if the build is green.
$bytecode = @{ "1.8.9" = 52; "1.16.1" = 52; "1.16.5" = 52; "1.20.4" = 61; "1.21.11" = 65 }
foreach ($v in $Versions) { if (-not $bytecode.ContainsKey($v)) { throw "version outside the matrix: $v (closed matrix: $($bytecode.Keys -join ', '))" } }
$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE ".gradle" }
New-Item -ItemType Directory -Force $work | Out-Null
$cells = [ordered]@{}   # cell -> column (version, "26.2" or "*") -> @(verdict, detail)

function Set-Cell([string]$Cell, [string]$Col, [string]$Verdict, [string]$Detail) {
    if (-not $cells.Contains($Cell)) { $cells[$Cell] = [ordered]@{} }
    $cells[$Cell][$Col] = @($Verdict, $Detail)
}

function Get-RedCount {
    $n = 0
    foreach ($name in $cells.Keys) { foreach ($c in $cells[$name].Keys) { if ($cells[$name][$c][0] -ne "VERT") { $n++ } } }
    return $n
}

function Write-Lines([string]$Path, [string[]]$Lines) {
    New-Item -ItemType Directory -Force (Split-Path $Path) | Out-Null
    [IO.File]::WriteAllText($Path, (($Lines -join "`n") + "`n"), $utf8)
}

function Invoke-Gradle([string[]]$GradleArgs, [string]$Log) {
    $p = Start-Process -FilePath (Join-Path $root "gradlew.bat") -ArgumentList (@("-p", "`"$platform`"") + $GradleArgs) -WorkingDirectory $root `
         -RedirectStandardOutput $Log -RedirectStandardError "$Log.err" -PassThru -WindowStyle Hidden
    $null = $p.Handle   # without an open handle, ExitCode stays $null
    $p.WaitForExit()
    return $p.ExitCode
}

# state of a task in Gradle's "plain" output: EXECUTEE (no suffix), UP-TO-DATE, FAILED, ... or ABSENTE
function Get-TaskState([string]$Text, [string]$Task) {
    $m = [regex]::Match($Text, "(?m)^> Task " + [regex]::Escape($Task) + "(?: ([A-Z-]+))?\r?$")
    if (-not $m.Success) { return "ABSENTE" }
    if ($m.Groups[1].Success) { return $m.Groups[1].Value }
    return "EXECUTEE"
}

function Get-TaskFailure([string]$Text, [string]$Task) {
    $m = [regex]::Match($Text, "Execution failed for task '" + [regex]::Escape($Task) + "'\.\r?\n> ([^\r\n]*)")
    if ($m.Success) { return " : " + $m.Groups[1].Value }
    return ""
}

function Step-Admission {
    $declared = @([regex]::Matches([IO.File]::ReadAllText((Join-Path $platform "settings.gradle.kts")), 'version\("([^"]+)"\)') | ForEach-Object { $_.Groups[1].Value })
    $onDisk = @(Get-ChildItem (Join-Path $platform "versions") -Directory | ForEach-Object { $_.Name })
    $known = @($bytecode.Keys)
    $problems = @()
    foreach ($v in ($declared + $onDisk + $known | Sort-Object -Unique)) {
        $missing = @()
        if ($declared -notcontains $v) { $missing += "settings.gradle.kts" }
        if ($onDisk -notcontains $v) { $missing += "platform/versions/$v" }
        if ($known -notcontains $v) { $missing += "this script's bytecode oracle" }
        if (-not (Test-Path (Join-Path $platform "versions\$v\pins.sha256"))) { $missing += "pins.sha256" }
        if (-not (Test-Path (Join-Path $data "classes-$v.txt"))) { $missing += "docs/p3-gate/classes-$v.txt" }
        if (-not (Test-Path (Join-Path $data "modules-$v.txt"))) { $missing += "docs/p3-gate/modules-$v.txt" }
        if ($missing.Count -gt 0) { $problems += "${v}: missing $($missing -join ', ')" }
    }
    if ($problems.Count -eq 0) { Set-Cell "admission" "*" "VERT" "$($known.Count) versions, each declared, present, pinned, with a baseline" } else { Set-Cell "admission" "*" "ROUGE" ($problems -join " ; ") }
}

function Step-Plugins {
    $bad = @(); $n = 0
    foreach ($l in [IO.File]::ReadLines((Join-Path $platform "plugins.sha256"))) {
        $m = [regex]::Match($l, '^([0-9a-f]{64})\s+(\S+)$')
        if (-not $m.Success) { continue }
        $want = $m.Groups[1].Value; $coord = $m.Groups[2].Value
        $g, $a, $ver = $coord -split ':'
        $jars = @(Get-ChildItem (Join-Path $gradleHome "caches\modules-2\files-2.1\$g\$a\$ver") -Recurse -Filter "$a-$ver.jar" -ErrorAction SilentlyContinue)
        if ($jars.Count -eq 0) { $bad += "${coord}: jar missing from the Gradle cache (run a platform/ build first)"; continue }
        # every cached copy must be the pin: a different second copy means Gradle may have taken the other one
        foreach ($j in $jars) { $n++; $h = (Get-FileHash $j.FullName -Algorithm SHA256).Hash.ToLower(); if ($h -ne $want) { $bad += "${coord}: $h instead of $want" } }
    }
    if ($bad.Count -eq 0 -and $n -gt 0) { Set-Cell "plugins" "*" "VERT" "$n plugin jars = platform/plugins.sha256"; return }
    if ($n -eq 0 -and $bad.Count -eq 0) { $bad = @("platform/plugins.sha256 contains no line") }
    Set-Cell "plugins" "*" "ROUGE" ($bad -join " ; ")
}

function Get-SourceHashes {
    $dirs = @(Join-Path $platform "src") + @(Get-ChildItem (Join-Path $platform "versions") -Directory | ForEach-Object { Join-Path $_.FullName "src" } | Where-Object { Test-Path $_ })
    $h = @{}
    foreach ($f in ($dirs | ForEach-Object { Get-ChildItem $_ -Recurse -File })) { $h[$f.FullName.Substring($platform.Length)] = (Get-FileHash $f.FullName -Algorithm SHA256).Hash }
    return $h
}

function Step-Refresh {
    $active = [regex]::Match([IO.File]::ReadAllText((Join-Path $platform "stonecutter.gradle.kts")), 'stonecutter active "([^"]+)"').Groups[1].Value
    $vcs = [regex]::Match([IO.File]::ReadAllText((Join-Path $platform "settings.gradle.kts")), 'vcsVersion = "([^"]+)"').Groups[1].Value
    if (-not $vcs -or $active -ne $vcs) { Set-Cell "refresh" "*" "ROUGE" "active version '$active', vcsVersion '$vcs': the shared sources must stay in the state of vcsVersion"; return }
    $before = Get-SourceHashes
    $code = Invoke-Gradle @("`"Refresh active project`"", "--console=plain") (Join-Path $work "refresh.log")
    if ($code -ne 0) {
        $why = @(Get-Content (Join-Path $work "refresh.log.err") -ErrorAction SilentlyContinue | Where-Object { $_.Trim() } | Select-Object -First 1)
        Set-Cell "refresh" "*" "ROUGE" ("Refresh active project: code $code" + $(if ($why) { ": " + $why[0] } else { "" }) + " (see platform\build\gate\refresh.log)"); return
    }
    $after = Get-SourceHashes
    $changed = @(@($before.Keys) + @($after.Keys) | Sort-Object -Unique | Where-Object { $before[$_] -ne $after[$_] })
    if ($changed.Count -eq 0) { Set-Cell "refresh" "*" "VERT" "$($after.Count) sources unchanged, active version $active"; return }
    Set-Cell "refresh" "*" "ROUGE" ("the refresh modified $($changed.Count) source(s): " + (($changed | Select-Object -First 5) -join ", ") + " (shared text outside the state of $vcs)")
}

function Step-Gradle {
    $tasks = @()
    foreach ($v in $Versions) {
        if ($Only -contains "pins") { $tasks += ":${v}:verifyPins", "--rerun" }
        if ($Only -contains "core") { $tasks += ":${v}:verifyCore", "--rerun", ":${v}:coreCheck", "--rerun" }
        if ($Only -contains "build") { $tasks += ":${v}:build" }
    }
    $log = Join-Path $work "gradle.log"
    $code = Invoke-Gradle (@("--continue", "--console=plain") + $tasks) $log
    $text = [IO.File]::ReadAllText($log)
    foreach ($v in $Versions) {
        $one = @(
            @("pins", @("verifyPins")),
            @("core", @("verifyCore", "coreCheck")),
            @("build", @("build"))
        )
        foreach ($c in $one) {
            if ($Only -notcontains $c[0]) { continue }
            $bad = @()
            foreach ($t in $c[1]) {
                $full = ":${v}:$t"; $state = Get-TaskState $text $full
                # a --rerun task must have executed; build (lifecycle) may show UP-TO-DATE
                $fresh = if ($t -eq "build") { @("EXECUTEE", "UP-TO-DATE") } else { @("EXECUTEE") }
                if ($fresh -notcontains $state) { $bad += "$full $state" + $(if ($state -eq "FAILED") { Get-TaskFailure $text $full } else { "" }) }
            }
            if ($bad.Count -eq 0) { Set-Cell $c[0] $v "VERT" ($c[1] -join " + ") } else { Set-Cell $c[0] $v "ROUGE" (($bad -join " ; ") + " (see platform\build\gate\gradle.log)") }
        }
    }
    if ($code -ne 0 -and (Get-RedCount) -eq 0) {
        Set-Cell "build" "*" "ROUGE" "gradlew code $code with no task identified as failed, see platform\build\gate\gradle.log"
    }
}

function Step-Classes([string]$v) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $jar = Get-ChildItem (Join-Path $platform "versions\$v\build\libs") -Filter *.jar -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $jar) { return @("ROUGE", "no jar in platform\versions\$v\build\libs: run the build step") }
    $names = New-Object Collections.Generic.List[string]; $wrong = New-Object Collections.Generic.List[string]
    $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        foreach ($e in $zip.Entries) {
            if (-not $e.FullName.EndsWith(".class")) { continue }
            $names.Add($e.FullName)
            $s = $e.Open(); $b = New-Object byte[] 8; $n = 0
            try { while ($n -lt 8) { $r = $s.Read($b, $n, 8 - $n); if ($r -le 0) { break }; $n += $r } } finally { $s.Dispose() }
            $major = ([int]$b[6] -shl 8) -bor [int]$b[7]
            if ($n -lt 8 -or $b[0] -ne 0xCA -or $b[1] -ne 0xFE -or $b[2] -ne 0xBA -or $b[3] -ne 0xBE -or $major -ne $bytecode[$v]) { $wrong.Add("$($e.FullName) (major $major)") }
        }
    } finally { $zip.Dispose() }
    if ($wrong.Count -gt 0) { return @("ROUGE", "bytecode: $($wrong.Count) class(es) outside major $($bytecode[$v]), e.g. $($wrong[0])") }
    $sorted = [string[]]$names.ToArray(); [Array]::Sort($sorted, [StringComparer]::Ordinal)

    $listFile = Join-Path $data "classes-$v.txt"
    if ($Accept) { Write-Lines $listFile $sorted; return @("VERT", "list written: $($sorted.Count) classes (to justify in the commit message)") }
    if (-not (Test-Path $listFile)) { return @("ROUGE", "no baseline ${listFile}: -Accept to write it") }
    $old = [string[]]@(Get-Content $listFile)
    $added = @($sorted | Where-Object { $old -notcontains $_ }); $removed = @($old | Where-Object { $sorted -notcontains $_ })
    if ($added.Count -eq 0 -and $removed.Count -eq 0) { return @("VERT", "$($sorted.Count) classes, major $($bytecode[$v]), list unchanged") }
    $shown = (@($added | Select-Object -First 6 | ForEach-Object { "+ $_" }) + @($removed | Select-Object -First 6 | ForEach-Object { "- $_" })) -join " ; "
    return @("ROUGE", "$($old.Count) -> $($sorted.Count) classes, +$($added.Count) -$($removed.Count) : $shown")
}

function Step-Smoke([string]$v) {
    & (Join-Path $PSScriptRoot "smoke-matrix.ps1") -Version $v | Out-Null
    if ($LASTEXITCODE -ne 0) { return @("ROUGE", "smoke-matrix.ps1: code $LASTEXITCODE, see platform\build\smoke\$v") }
    return @("VERT", "menu, packet host, render")
}

function Step-Modules([string]$v) {
    $f = Join-Path $platform "build\smoke\$v\modules.txt"
    if (-not (Test-Path $f)) { return @("ROUGE", "no modules.txt for ${v}: run the smoke step") }
    $lines = [string[]]@(Get-Content $f)
    $file = Join-Path $data "modules-$v.txt"
    if ($Accept) { Write-Lines $file $lines; return @("VERT", ("baseline written (to justify in the commit message): " + ($lines -join " | "))) }
    if (-not (Test-Path $file)) { return @("ROUGE", "no baseline ${file}: -Accept to write it") }
    $base = [string[]]@(Get-Content $file)
    if (($base -join "`n") -ne ($lines -join "`n")) { return @("ROUGE", ("smoke: " + ($lines -join " | ") + " ; baseline: " + ($base -join " | "))) }
    return @("VERT", "mixins and modules equal to the baseline")
}

function Step-Render {
    $lines = [ordered]@{}
    foreach ($v in $Versions) {
        $f = Join-Path $platform "build\smoke\$v\render.txt"
        if (-not (Test-Path $f)) { Set-Cell "render" "*" "ROUGE" "no render.txt for ${v}: run the smoke step"; return }
        $lines[$v] = ([IO.File]::ReadAllText($f)).Trim()
    }
    $distinct = @($lines.Values | Sort-Object -Unique)
    if ($distinct.Count -ne 1) { Set-Cell "render" "*" "ROUGE" ("different lines: " + (($lines.Keys | ForEach-Object { "$_ = $($lines[$_])" }) -join " ; ")); return }
    $file = Join-Path $data "render.txt"
    if ($Accept) { Write-Lines $file @($distinct[0]); Set-Cell "render" "*" "VERT" "baseline written: $($distinct[0])"; return }
    if (-not (Test-Path $file)) { Set-Cell "render" "*" "ROUGE" "no baseline ${file}: -Accept to write it"; return }
    $base = ([IO.File]::ReadAllText($file)).Trim()
    if ($base -ne $distinct[0]) { Set-Cell "render" "*" "ROUGE" "identical on $($Versions.Count) versions but '$($distinct[0])' instead of the baseline '$base'"; return }
    Set-Cell "render" "*" "VERT" "identical on $($Versions.Count) versions: $base"
}

function Step-Root {
    $out = New-Object Collections.Generic.List[string]
    & (Join-Path $PSScriptRoot "gate.ps1") -Only $RootSteps -SmokeWith $SmokeWith 6>&1 | ForEach-Object { $t = "$_"; $out.Add($t); Write-Host "  [26.2] $t" }
    [IO.File]::WriteAllText((Join-Path $work "root.log"), (($out -join "`n") + "`n"), $utf8)
    $found = 0
    foreach ($l in $out) {
        # (?s): a red detail from gate.ps1 spans several lines in a single message
        $m = [regex]::Match($l, '(?s)^(build|smoke|fingerprint|classes)\s+(VERT|ROUGE)\s+(.*)$')
        if ($m.Success) { $found++; Set-Cell $m.Groups[1].Value "26.2" $m.Groups[2].Value (($m.Groups[3].Value -replace '\s*\r?\n\s*', ' ; ').Trim()) }
    }
    if ($found -ne $RootSteps.Count) { Set-Cell "build" "26.2" "ROUGE" "gate.ps1 returned only $found step(s) out of $($RootSteps.Count): see platform\build\gate\root.log" }
}

# order: admission and plugin verification before any Gradle, the refresh before compilation
if ($Only -contains "admission") { Step-Admission }
if ($Only -contains "plugins") { Step-Plugins }
if ($Only -contains "refresh") { Step-Refresh }
if (@("pins", "core", "build") | Where-Object { $Only -contains $_ }) { Step-Gradle }
if ($Only -contains "classes") {
    foreach ($v in $Versions) {
        $r = if ($cells.Contains("build") -and $cells["build"].Contains($v) -and $cells["build"][$v][0] -ne "VERT") { @("ROUGE", "build red: cell not evaluated") } else { Step-Classes $v }
        Set-Cell "classes" $v $r[0] $r[1]
    }
}
if ($Only -contains "smoke") {
    foreach ($v in $Versions) { $r = Step-Smoke $v; Set-Cell "smoke" $v $r[0] $r[1] }
}
if ($Only -contains "modules") {
    foreach ($v in $Versions) { $r = Step-Modules $v; Set-Cell "modules" $v $r[0] $r[1] }
}
if ($Only -contains "render") { Step-Render }
if ($Only -contains "root") { Step-Root }

# table: one row per cell, one column per version; "*" = matrix cell (a single value)
$cols = @($Versions)
if ($Only -contains "root") { $cols += "26.2" }
Write-Host ""
Write-Host (("{0,-12}" -f "cell") + (($cols | ForEach-Object { "{0,-9}" -f $_ }) -join "") + "matrix")
foreach ($name in $cells.Keys) {
    $row = "{0,-12}" -f $name
    foreach ($c in $cols) { $row += "{0,-9}" -f $(if ($cells[$name].Contains($c)) { $cells[$name][$c][0] } else { "." }) }
    $row += $(if ($cells[$name].Contains("*")) { $cells[$name]["*"][0] } else { "." })
    Write-Host $row
}
$red = Get-RedCount
Write-Host ""
foreach ($name in $cells.Keys) {
    foreach ($c in $cells[$name].Keys) {
        $cell = $cells[$name][$c]
        if ($cell[0] -ne "VERT" -or $c -eq "*" -or $c -eq "26.2") { Write-Host ("{0,-6} {1,-12} {2,-8} {3}" -f $cell[0], $name, $c, $cell[1]) }
    }
}
Write-Host $(if ($red -eq 0) { "GATE MATRICE VERT" } else { "GATE MATRICE ROUGE ($red cell(s))" })
exit $(if ($red -eq 0) { 0 } else { 1 })
