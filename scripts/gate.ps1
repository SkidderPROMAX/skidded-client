# P2 gate, to run before every commit (decision, thresholds and initial measurement: docs/p2-gate.md).
#   build        ./gradlew build on 26.2 (verifyPins, compilation, jar)
#   smoke        scripts/smoke.ps1 without third-party mods, then once per -SmokeWith variant
#   fingerprint  the shared code compiled against 1.21.11 (scratch copy, direct javac): every error must appear in
#                docs/p2-gate/fingerprint-1.21.11.txt with a count at most equal. A new or more frequent error is red.
#   classes      the classes of the 26.2 jar are exactly those of docs/p2-gate/classes-26.2.txt
# usage: scripts/gate.ps1 [-Only build,smoke,fingerprint,classes] [-SmokeWith Sodium,Sodium+Vfp] [-Work <scratch folder>] [-AcceptClasses] [-WriteBaseline]
#   -SmokeWith      smoke variants in addition to the bare smoke, with the commit's third-party mods: Sodium, Vfp, Baritone, combinable with "+"
#   -AcceptClasses  rewrites classes-26.2.txt: for a commit that adds or renames classes on purpose, write the delta in the message
#   -WriteBaseline  rewrites fingerprint-1.21.11.txt: initial measurement, or re-baseline justified in the commit message
# exit code: 0 green, 1 red
param(
    [string[]]$Only = @("build", "smoke", "fingerprint", "classes"),
    [string[]]$SmokeWith = @(),
    [string]$Work = "",
    [switch]$AcceptClasses,
    [switch]$WriteBaseline
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $Work) { $Work = Join-Path $root "build\gate\1.21.11" }
$data = Join-Path $root "docs\p2-gate"
$utf8 = New-Object Text.UTF8Encoding($false)
$verdicts = [ordered]@{}

function Invoke-Gradle([string]$Dir, [string[]]$GradleArgs, [string]$Log) {
    New-Item -ItemType Directory -Force (Split-Path $Log) | Out-Null
    $p = Start-Process -FilePath (Join-Path $root "gradlew.bat") -ArgumentList (@("-p", "`"$Dir`"") + $GradleArgs) -WorkingDirectory $root `
         -RedirectStandardOutput $Log -RedirectStandardError "$Log.err" -PassThru -WindowStyle Hidden
    $null = $p.Handle   # see smoke.ps1: without an open handle, ExitCode stays $null
    $p.WaitForExit()
    return $p.ExitCode
}

function Write-Lines([string]$Path, [string[]]$Lines) {
    [IO.File]::WriteAllText($Path, (($Lines -join "`n") + "`n"), $utf8)
}

function Read-Counts([string]$Path) {
    $h = @{}
    foreach ($l in [IO.File]::ReadLines($Path)) { if ($l -match '^(\d+)\t(.*)$') { $h[$Matches[2]] = [int]$Matches[1] } }
    return $h
}

function Step-Build {
    $code = Invoke-Gradle $root @("build", "--console=plain") (Join-Path $root "build\gate\build.log")
    if ($code -ne 0) { return @("ROUGE", "gradlew build: code $code, see build\gate\build.log") }
    return @("VERT", "gradlew build")
}

function Step-Smoke {
    $done = @("no third-party mods")
    foreach ($variant in @("") + $SmokeWith) {
        $params = @{ Name = "gate-smoke" }
        if ($variant) { $params.Name += "-" + ($variant -replace '\+', '-'); $variant -split '\+' | ForEach-Object { $params[$_] = $true }; $done += $variant }
        & (Join-Path $PSScriptRoot "smoke.ps1") @params | Out-Null
        if ($LASTEXITCODE -ne 0) { return @("ROUGE", "smoke ${variant}: code $LASTEXITCODE, see build\smoke\$($params.Name)") }
    }
    return @("VERT", ("smoke: " + ($done -join ", ")))   # parentheses: without them the comma binds before the + and the variant list drops out of the summary
}

function Step-Fingerprint {
    # 1. Scratch copy: catalog and access widener adapted to 1.21.11, shared sources copied as they are
    New-Item -ItemType Directory -Force (Join-Path $Work "gradle"), (Join-Path $Work "src\main\resources") | Out-Null
    foreach ($f in "build.gradle.kts", "settings.gradle.kts") { Copy-Item (Join-Path $PSScriptRoot "gate\1.21.11\$f") $Work -Force }
    Copy-Item (Join-Path $root "gradle.properties") $Work -Force

    $cat = [IO.File]::ReadAllText((Join-Path $root "gradle\libs.versions.toml"))
    foreach ($line in Get-Content (Join-Path $PSScriptRoot "gate\1.21.11\overlay.properties")) {
        if ($line -match '^\s*#' -or $line -notmatch '=') { continue }
        $k, $v = $line -split '=', 2
        $re = '(?m)^' + [regex]::Escape($k) + ' = "[^"]*"(?=\r?$)'
        if ([regex]::Matches($cat, $re).Count -ne 1) { throw "overlay: key '$k' does not appear exactly once in libs.versions.toml" }
        $cat = [regex]::Replace($cat, $re, $k + ' = "' + $v + '"')
    }
    $loomId = 'id = "net.fabricmc.fabric-loom"'
    if ([regex]::Matches($cat, [regex]::Escape($loomId)).Count -ne 1) { throw "overlay: Loom plugin not found in libs.versions.toml" }
    $cat = $cat.Replace($loomId, 'id = "net.fabricmc.fabric-loom-remap"')
    [IO.File]::WriteAllText((Join-Path $Work "gradle\libs.versions.toml"), $cat, $utf8)

    $aw = [IO.File]::ReadAllText((Join-Path $root "src\main\resources\meteor-client.classtweaker"))
    $awNamed = $aw -replace '^classTweaker(\s+)v1(\s+)official', 'classTweaker$1v1$2named'
    if ($awNamed -eq $aw) { throw "overlay: header 'classTweaker v1 official' not found in meteor-client.classtweaker" }
    [IO.File]::WriteAllText((Join-Path $Work "src\main\resources\meteor-client.classtweaker"), $awNamed, $utf8)

    $null = robocopy (Join-Path $root "src\main\java") (Join-Path $Work "src\main\java") /MIR /NFL /NDL /NJH /NJS /NP
    if ($LASTEXITCODE -ge 8) { throw "robocopy failed (code $LASTEXITCODE)" }
    # The cosmetics source set of build.gradle.kts (platform/ core, plain Java), in the jar next to the shared code: same list
    $core = Join-Path $root "platform\src\main\java\skidded\core"
    foreach ($d in "cosmetics", "json", "model") {
        $null = robocopy (Join-Path $core $d) (Join-Path $Work "src\main\java\skidded\core\$d") /MIR /NFL /NDL /NJH /NJS /NP
        if ($LASTEXITCODE -ge 8) { throw "robocopy failed (code $LASTEXITCODE)" }
    }
    New-Item -ItemType Directory -Force (Join-Path $Work "src\main\java\skidded\core\module") | Out-Null
    Copy-Item (Join-Path $core "module\Keys.java") (Join-Path $Work "src\main\java\skidded\core\module") -Force

    # 2. 1.21.11 compilation classpath (Loom downloads and remaps: slow the first time)
    $code = Invoke-Gradle $Work @("gateInfo", "--console=plain") (Join-Path $Work "gradle.log")
    if ($code -ne 0) { return @("ROUGE", "cannot build the 1.21.11 classpath: code $code, see $Work\gradle.log") }

    # 3. Direct javac. should-stop.ifError=FLOW: without it, a syntax error (e.g. a language feature too recent for the target)
    # stops javac before attribution and hides all the API errors.
    $javac = (Get-Content (Join-Path $Work "build\gate\javac.txt") -Raw).Trim()
    $cp = ((Get-Content (Join-Path $Work "build\gate\classpath.txt")) | ForEach-Object { $_.Replace('\', '/') }) -join ';'
    $sources = Get-ChildItem (Join-Path $Work "src\main\java") -Recurse -Filter *.java | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
    $out = Join-Path $Work "build\gate\classes"
    Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $out | Out-Null
    $argFile = Join-Path $Work "build\gate\javac.args"
    Write-Lines $argFile (@("--release 21", "-XDrawDiagnostics", "-XDshould-stop.ifError=FLOW", "-Xmaxerrs 1000000", "-Xmaxwarns 0", "-proc:none",
        "-encoding UTF-8", "-d `"$($out.Replace('\', '/'))`"", "-cp `"$cp`"") + $sources)
    $diag = Join-Path $Work "build\gate\javac.diag"
    $p = Start-Process -FilePath $javac -ArgumentList "`"@$argFile`"" -WorkingDirectory $Work -RedirectStandardOutput "$diag.out" -RedirectStandardError $diag `
         -PassThru -WindowStyle Hidden
    $null = $p.Handle
    $p.WaitForExit()

    # 4. Fingerprint: diagnostic + symbol, without file, line or location, so that moving a file does not change it
    $items = @{}; $total = 0
    foreach ($l in [IO.File]::ReadLines($diag)) {
        if ($l -notmatch '^(?:[A-Za-z]:)?[^:]*\.java:\d+:\d+: (compiler\.err\.[\w.]+)(?:: (.*))?$') { continue }
        $detail = "$($Matches[2])" -replace ', \(compiler\.misc\.location(\.1)?: .*\)$', ''
        $item = $Matches[1] + "|" + $detail
        $items[$item] = 1 + [int]$items[$item]; $total++
    }
    if ($total -eq 0) { return @("ROUGE", "javac produced no error: invalid measurement (classpath? see $diag)") }
    $keys = [string[]]@($items.Keys); [Array]::Sort($keys, [StringComparer]::Ordinal)
    $current = $keys | ForEach-Object { "$($items[$_])`t$_" }
    Write-Lines (Join-Path $Work "build\gate\fingerprint-current.txt") $current

    $baseFile = Join-Path $data "fingerprint-1.21.11.txt"
    if ($WriteBaseline) {
        New-Item -ItemType Directory -Force $data | Out-Null
        Write-Lines $baseFile $current
        return @("VERT", "baseline written: $total errors, $($items.Count) distinct fingerprints")
    }
    $base = Read-Counts $baseFile
    $baseTotal = ($base.Values | Measure-Object -Sum).Sum
    $over = @($items.Keys | Where-Object { $items[$_] -gt [int]$base[$_] } | Sort-Object { $items[$_] - [int]$base[$_] } -Descending)
    $gone = @($base.Keys | Where-Object { -not $items.ContainsKey($_) }).Count
    $detailText = "$total errors (baseline $baseTotal), $($items.Count) fingerprints (baseline $($base.Count)), $gone gone"
    if ($over.Count -eq 0) { return @("VERT", $detailText) }
    $new = @($over | Where-Object { -not $base.ContainsKey($_) }).Count
    $lines = $over | Select-Object -First 15 | ForEach-Object { "      +$($items[$_] - [int]$base[$_])  $_" }
    return @("ROUGE", ("$detailText ; $($over.Count) fingerprints up, $new of them new:`n" + ($lines -join "`n")))
}

function Step-Classes {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $jar = Get-ChildItem (Join-Path $root "build\libs") -Filter *.jar | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $jar) { return @("ROUGE", "no jar in build\libs: run the build step") }
    $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try { $names = [string[]]@($zip.Entries | Where-Object { $_.FullName.EndsWith(".class") } | ForEach-Object { $_.FullName }) } finally { $zip.Dispose() }
    [Array]::Sort($names, [StringComparer]::Ordinal)

    $listFile = Join-Path $data "classes-26.2.txt"
    # a missing baseline is red, as in gate-matrix.ps1: a deleted file must not turn the check into a silent rewrite
    if (-not (Test-Path $listFile)) {
        if (-not $AcceptClasses) { return @("ROUGE", "no baseline ${listFile}: -AcceptClasses to write it") }
        New-Item -ItemType Directory -Force $data | Out-Null; Write-Lines $listFile $names; return @("VERT", "list written: $($names.Count) classes in $($jar.Name)")
    }
    $old = [string[]]@(Get-Content $listFile)
    $added = @($names | Where-Object { $old -notcontains $_ }); $removed = @($old | Where-Object { $names -notcontains $_ })
    if ($added.Count -eq 0 -and $removed.Count -eq 0) { return @("VERT", "$($names.Count) classes, list unchanged") }
    $delta = "$($old.Count) -> $($names.Count) classes, +$($added.Count) -$($removed.Count)"
    if ($AcceptClasses) { Write-Lines $listFile $names; return @("VERT", "list rewritten (to justify in the commit message): $delta") }
    $shown = (@($added | Select-Object -First 8 | ForEach-Object { "      + $_" }) + @($removed | Select-Object -First 8 | ForEach-Object { "      - $_" })) -join "`n"
    return @("ROUGE", "$delta :`n$shown")
}

$steps = [ordered]@{ build = ${function:Step-Build}; smoke = ${function:Step-Smoke}; fingerprint = ${function:Step-Fingerprint}; classes = ${function:Step-Classes} }
foreach ($name in $steps.Keys) {
    if ($Only -notcontains $name) { $verdicts[$name] = @("IGNORE", ""); continue }
    $t = Get-Date
    try { $verdicts[$name] = & $steps[$name] } catch { $verdicts[$name] = @("ROUGE", "exception: $($_.Exception.Message)") }
    $verdicts[$name][1] += "  [" + [int]((Get-Date) - $t).TotalSeconds + " s]"
    Write-Host ("{0,-12} {1,-6} {2}" -f $name, $verdicts[$name][0], $verdicts[$name][1])
}
$red = @($verdicts.Values | Where-Object { $_[0] -eq "ROUGE" }).Count
Write-Host $(if ($red -eq 0) { "GATE VERT" } else { "GATE ROUGE ($red step(s))" })
exit $(if ($red -eq 0) { 0 } else { 1 })
