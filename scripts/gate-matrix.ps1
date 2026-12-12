# Gate de matrice de P3d (docs/p3-matrix.md) : une cellule par (version, controle). Une cellule rouge = phase non sortie.
#   admission  la matrice est fermee et complete : settings.gradle.kts, platform/versions/*, l'oracle de bytecode ci-dessous, pins.sha256 et
#              la baseline de classes de chaque version designent exactement les memes versions (aucune version a moitie ajoutee)
#   pins     verifyPins : SHA-256 des jars de la chaine d'outils de la version (platform/versions/<v>/pins.sha256)
#   core     verifyCore (coeur compile seul, --release 8, sans directive) puis coreCheck (execute sous le JDK du jeu)
#   build    gradlew :<v>:build (compilation au --release de la version, jar remappe)
#   classes  les classes du jar sont exactement celles de docs/p3-gate/classes-<v>.txt, toutes au niveau de bytecode de la version
#   smoke    scripts/smoke-matrix.ps1 : menu, hote de paquets, sonde de rendu, sortie 0 (bureau Windows dedie, sans fenetre chez vous)
#   render   la ligne de rendu est la meme sur toutes les versions et egale a docs/p3-gate/render.txt
#   modules  les deux lignes du smoke "mixins" (toutes les cibles de mixins se chargent) et "modules" (capacites de l'hote, modules actives
#            et refuses selon leur plage, aucune erreur, le jeu tique) sont egales a docs/p3-gate/modules-<v>.txt
#   plugins  SHA-256 des jars de plugins de build dans le cache Gradle = platform/plugins.sha256 (a lancer apres un premier build)
#   refresh  "Refresh active project" ne change aucun source, et la version active de Stonecutter est vcsVersion
#   root     26.2 : scripts/gate.ps1 (build, smoke, empreinte 1.21.11 des sources racine, 1 393 classes)
# usage : scripts/gate-matrix.ps1 [-Versions 1.8.9,1.16.5] [-Only admission,pins,core,build,classes,smoke,render,modules,plugins,refresh,root] [-SmokeWith Sodium,Sodium+Vfp] [-RootSteps build,smoke,fingerprint,classes] [-Accept]
#   -RootSteps  les etapes de scripts/gate.ps1 jouees par la cellule root (toutes par defaut)
#   -Accept  reecrit les baselines classes-<v>.txt, render.txt et modules-<v>.txt : a justifier dans le message du commit. Ne rattrape jamais un mauvais niveau de bytecode.
#   Une cellule non demandee par -Only n'est pas evaluee ; classes, render et modules lisent alors le jar et les fichiers du dernier run.
# code de sortie : 0 vert, 1 rouge
param(
    [string[]]$Versions = @("1.21.11", "1.20.4", "1.16.5", "1.16.1", "1.8.9"),
    [string[]]$Only = @("admission", "pins", "core", "build", "classes", "smoke", "render", "modules", "plugins", "refresh", "root"),
    [string[]]$SmokeWith = @("Sodium", "Sodium+Vfp"),
    [string[]]$RootSteps = @("build", "smoke", "fingerprint", "classes"),
    [switch]$Accept
)
$ErrorActionPreference = "Stop"
# powershell -File passe "a,b" en une seule chaine : on decoupe nous-memes
$Versions = @($Versions | ForEach-Object { $_ -split ',' }); $Only = @($Only | ForEach-Object { $_ -split ',' }); $SmokeWith = @($SmokeWith | ForEach-Object { $_ -split ',' }); $RootSteps = @($RootSteps | ForEach-Object { $_ -split ',' })
$root = Split-Path -Parent $PSScriptRoot
$platform = Join-Path $root "platform"
$data = Join-Path $root "docs\p3-gate"
$work = Join-Path $platform "build\gate"
$utf8 = New-Object Text.UTF8Encoding($false)
# Niveau de bytecode attendu (52 = Java 8, 61 = Java 17, 65 = Java 21). Oracle independant de requiredJava : un --release 21
# mis "pour que ca compile" sous 1.8.9 est rouge ici, meme si le build est vert.
$bytecode = @{ "1.8.9" = 52; "1.16.1" = 52; "1.16.5" = 52; "1.20.4" = 61; "1.21.11" = 65 }
foreach ($v in $Versions) { if (-not $bytecode.ContainsKey($v)) { throw "version hors matrice : $v (matrice fermee : $($bytecode.Keys -join ', '))" } }
$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE ".gradle" }
New-Item -ItemType Directory -Force $work | Out-Null
$cells = [ordered]@{}   # cellule -> colonne (version, "26.2" ou "*") -> @(verdict, detail)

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
    $null = $p.Handle   # sans handle ouvert, ExitCode reste $null
    $p.WaitForExit()
    return $p.ExitCode
}

# etat d'une tache dans la sortie "plain" de Gradle : EXECUTEE (pas de suffixe), UP-TO-DATE, FAILED, ... ou ABSENTE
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
        if ($known -notcontains $v) { $missing += "l'oracle de bytecode de ce script" }
        if (-not (Test-Path (Join-Path $platform "versions\$v\pins.sha256"))) { $missing += "pins.sha256" }
        if (-not (Test-Path (Join-Path $data "classes-$v.txt"))) { $missing += "docs/p3-gate/classes-$v.txt" }
        if (-not (Test-Path (Join-Path $data "modules-$v.txt"))) { $missing += "docs/p3-gate/modules-$v.txt" }
        if ($missing.Count -gt 0) { $problems += "$v : manque $($missing -join ', ')" }
    }
    if ($problems.Count -eq 0) { Set-Cell "admission" "*" "VERT" "$($known.Count) versions, chacune declaree, presente, epinglee, avec baseline" } else { Set-Cell "admission" "*" "ROUGE" ($problems -join " ; ") }
}

function Step-Plugins {
    $bad = @(); $n = 0
    foreach ($l in [IO.File]::ReadLines((Join-Path $platform "plugins.sha256"))) {
        $m = [regex]::Match($l, '^([0-9a-f]{64})\s+(\S+)$')
        if (-not $m.Success) { continue }
        $want = $m.Groups[1].Value; $coord = $m.Groups[2].Value
        $g, $a, $ver = $coord -split ':'
        $jars = @(Get-ChildItem (Join-Path $gradleHome "caches\modules-2\files-2.1\$g\$a\$ver") -Recurse -Filter "$a-$ver.jar" -ErrorAction SilentlyContinue)
        if ($jars.Count -eq 0) { $bad += "$coord : jar absent du cache Gradle (lancer d'abord un build de platform/)"; continue }
        # toute copie en cache doit etre le pin : une seconde copie differente veut dire que Gradle a pu prendre l'autre
        foreach ($j in $jars) { $n++; $h = (Get-FileHash $j.FullName -Algorithm SHA256).Hash.ToLower(); if ($h -ne $want) { $bad += "$coord : $h au lieu de $want" } }
    }
    if ($bad.Count -eq 0 -and $n -gt 0) { Set-Cell "plugins" "*" "VERT" "$n jars de plugins = platform/plugins.sha256"; return }
    if ($n -eq 0 -and $bad.Count -eq 0) { $bad = @("platform/plugins.sha256 ne contient aucune ligne") }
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
    if (-not $vcs -or $active -ne $vcs) { Set-Cell "refresh" "*" "ROUGE" "version active '$active', vcsVersion '$vcs' : les sources partagees doivent rester dans l'etat de vcsVersion"; return }
    $before = Get-SourceHashes
    $code = Invoke-Gradle @("`"Refresh active project`"", "--console=plain") (Join-Path $work "refresh.log")
    if ($code -ne 0) {
        $why = @(Get-Content (Join-Path $work "refresh.log.err") -ErrorAction SilentlyContinue | Where-Object { $_.Trim() } | Select-Object -First 1)
        Set-Cell "refresh" "*" "ROUGE" ("Refresh active project : code $code" + $(if ($why) { " : " + $why[0] } else { "" }) + " (voir platform\build\gate\refresh.log)"); return
    }
    $after = Get-SourceHashes
    $changed = @(@($before.Keys) + @($after.Keys) | Sort-Object -Unique | Where-Object { $before[$_] -ne $after[$_] })
    if ($changed.Count -eq 0) { Set-Cell "refresh" "*" "VERT" "$($after.Count) sources inchanges, version active $active"; return }
    Set-Cell "refresh" "*" "ROUGE" ("le refresh a modifie $($changed.Count) source(s) : " + (($changed | Select-Object -First 5) -join ", ") + " (texte partage hors de l'etat de $vcs)")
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
                # une tache --rerun doit s'etre executee ; build (cycle de vie) peut afficher UP-TO-DATE
                $fresh = if ($t -eq "build") { @("EXECUTEE", "UP-TO-DATE") } else { @("EXECUTEE") }
                if ($fresh -notcontains $state) { $bad += "$full $state" + $(if ($state -eq "FAILED") { Get-TaskFailure $text $full } else { "" }) }
            }
            if ($bad.Count -eq 0) { Set-Cell $c[0] $v "VERT" ($c[1] -join " + ") } else { Set-Cell $c[0] $v "ROUGE" (($bad -join " ; ") + " (voir platform\build\gate\gradle.log)") }
        }
    }
    if ($code -ne 0 -and (Get-RedCount) -eq 0) {
        Set-Cell "build" "*" "ROUGE" "gradlew code $code sans tache identifiee en echec, voir platform\build\gate\gradle.log"
    }
}

function Step-Classes([string]$v) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $jar = Get-ChildItem (Join-Path $platform "versions\$v\build\libs") -Filter *.jar -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $jar) { return @("ROUGE", "aucun jar dans platform\versions\$v\build\libs : lancer l'etape build") }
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
    if ($wrong.Count -gt 0) { return @("ROUGE", "bytecode : $($wrong.Count) classe(s) hors major $($bytecode[$v]), p. ex. $($wrong[0])") }
    $sorted = [string[]]$names.ToArray(); [Array]::Sort($sorted, [StringComparer]::Ordinal)

    $listFile = Join-Path $data "classes-$v.txt"
    if ($Accept) { Write-Lines $listFile $sorted; return @("VERT", "liste ecrite : $($sorted.Count) classes (a justifier dans le message du commit)") }
    if (-not (Test-Path $listFile)) { return @("ROUGE", "pas de baseline $listFile : -Accept pour l'ecrire") }
    $old = [string[]]@(Get-Content $listFile)
    $added = @($sorted | Where-Object { $old -notcontains $_ }); $removed = @($old | Where-Object { $sorted -notcontains $_ })
    if ($added.Count -eq 0 -and $removed.Count -eq 0) { return @("VERT", "$($sorted.Count) classes, major $($bytecode[$v]), liste inchangee") }
    $shown = (@($added | Select-Object -First 6 | ForEach-Object { "+ $_" }) + @($removed | Select-Object -First 6 | ForEach-Object { "- $_" })) -join " ; "
    return @("ROUGE", "$($old.Count) -> $($sorted.Count) classes, +$($added.Count) -$($removed.Count) : $shown")
}

function Step-Smoke([string]$v) {
    & (Join-Path $PSScriptRoot "smoke-matrix.ps1") -Version $v | Out-Null
    if ($LASTEXITCODE -ne 0) { return @("ROUGE", "smoke-matrix.ps1 : code $LASTEXITCODE, voir platform\build\smoke\$v") }
    return @("VERT", "menu, hote de paquets, rendu")
}

function Step-Modules([string]$v) {
    $f = Join-Path $platform "build\smoke\$v\modules.txt"
    if (-not (Test-Path $f)) { return @("ROUGE", "pas de modules.txt pour $v : lancer l'etape smoke") }
    $lines = [string[]]@(Get-Content $f)
    $file = Join-Path $data "modules-$v.txt"
    if ($Accept) { Write-Lines $file $lines; return @("VERT", ("baseline ecrite (a justifier dans le message du commit) : " + ($lines -join " | "))) }
    if (-not (Test-Path $file)) { return @("ROUGE", "pas de baseline $file : -Accept pour l'ecrire") }
    $base = [string[]]@(Get-Content $file)
    if (($base -join "`n") -ne ($lines -join "`n")) { return @("ROUGE", ("smoke : " + ($lines -join " | ") + " ; baseline : " + ($base -join " | "))) }
    return @("VERT", "mixins et modules egaux a la baseline")
}

function Step-Render {
    $lines = [ordered]@{}
    foreach ($v in $Versions) {
        $f = Join-Path $platform "build\smoke\$v\render.txt"
        if (-not (Test-Path $f)) { Set-Cell "render" "*" "ROUGE" "pas de render.txt pour $v : lancer l'etape smoke"; return }
        $lines[$v] = ([IO.File]::ReadAllText($f)).Trim()
    }
    $distinct = @($lines.Values | Sort-Object -Unique)
    if ($distinct.Count -ne 1) { Set-Cell "render" "*" "ROUGE" ("lignes differentes : " + (($lines.Keys | ForEach-Object { "$_ = $($lines[$_])" }) -join " ; ")); return }
    $file = Join-Path $data "render.txt"
    if ($Accept) { Write-Lines $file @($distinct[0]); Set-Cell "render" "*" "VERT" "baseline ecrite : $($distinct[0])"; return }
    if (-not (Test-Path $file)) { Set-Cell "render" "*" "ROUGE" "pas de baseline $file : -Accept pour l'ecrire"; return }
    $base = ([IO.File]::ReadAllText($file)).Trim()
    if ($base -ne $distinct[0]) { Set-Cell "render" "*" "ROUGE" "identique sur $($Versions.Count) versions mais '$($distinct[0])' au lieu de la baseline '$base'"; return }
    Set-Cell "render" "*" "VERT" "identique sur $($Versions.Count) versions : $base"
}

function Step-Root {
    $out = New-Object Collections.Generic.List[string]
    & (Join-Path $PSScriptRoot "gate.ps1") -Only $RootSteps -SmokeWith $SmokeWith 6>&1 | ForEach-Object { $t = "$_"; $out.Add($t); Write-Host "  [26.2] $t" }
    [IO.File]::WriteAllText((Join-Path $work "root.log"), (($out -join "`n") + "`n"), $utf8)
    $found = 0
    foreach ($l in $out) {
        # (?s) : un detail rouge de gate.ps1 tient sur plusieurs lignes dans un seul message
        $m = [regex]::Match($l, '(?s)^(build|smoke|fingerprint|classes)\s+(VERT|ROUGE)\s+(.*)$')
        if ($m.Success) { $found++; Set-Cell $m.Groups[1].Value "26.2" $m.Groups[2].Value (($m.Groups[3].Value -replace '\s*\r?\n\s*', ' ; ').Trim()) }
    }
    if ($found -ne $RootSteps.Count) { Set-Cell "build" "26.2" "ROUGE" "gate.ps1 n'a rendu que $found etape(s) sur $($RootSteps.Count) : voir platform\build\gate\root.log" }
}

# ordre : l'admission et la verification des plugins avant tout Gradle, le refresh avant la compilation
if ($Only -contains "admission") { Step-Admission }
if ($Only -contains "plugins") { Step-Plugins }
if ($Only -contains "refresh") { Step-Refresh }
if (@("pins", "core", "build") | Where-Object { $Only -contains $_ }) { Step-Gradle }
if ($Only -contains "classes") {
    foreach ($v in $Versions) {
        $r = if ($cells.Contains("build") -and $cells["build"].Contains($v) -and $cells["build"][$v][0] -ne "VERT") { @("ROUGE", "build rouge : cellule non evaluee") } else { Step-Classes $v }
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

# tableau : une ligne par cellule, une colonne par version ; "*" = cellule de matrice (une seule valeur)
$cols = @($Versions)
if ($Only -contains "root") { $cols += "26.2" }
Write-Host ""
Write-Host (("{0,-12}" -f "cellule") + (($cols | ForEach-Object { "{0,-9}" -f $_ }) -join "") + "matrice")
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
Write-Host $(if ($red -eq 0) { "GATE MATRICE VERT" } else { "GATE MATRICE ROUGE ($red cellule(s))" })
exit $(if ($red -eq 0) { 0 } else { 1 })
