# Smoke d'une version de la matrice (platform/, docs/p3-matrix.md) : lance `runClient` avec -Pskidded.smoke ; le mod
# demande l'arret normal du jeu apres l'ecran titre (SmokeMarker). Vert = sortie 0 ET les sept lignes
# "[skidded-smoke] menu", "[skidded-smoke] packet-port connected=false" (l'hote de la version se charge et repond hors
# partie), "[skidded-smoke] render rect=ok ... ok" (sonde de rendu : rectangle exact, texte blanc/noir, lu dans le
# framebuffer), "[skidded-smoke] mixins ... ok" (toutes les cibles de mixins se chargent), "[skidded-smoke] chat-in received=1
# ok" (un message de chat arrive une fois aux modules : le crochet du chat entrant est applique), "[skidded-smoke] host
# input=ok idle=ok" (une touche tenue par l'hote se lit tenue puis relachee ; hors partie chaque lecture repond "rien" au
# lieu de lever) et "[skidded-smoke] modules ... errors=0
# ticked=yes ok" (le gestionnaire active les modules que leur plage et l'hote permettent, refuse les autres, et le jeu
# tique). La ligne de rendu est ecrite dans render.txt : le meme texte doit sortir sur toutes les versions. Les quatre
# dernieres le sont dans modules.txt : propres a chaque version, comparees a docs/p3-gate/modules-<version>.txt par le gate.
# Log, rapports de crash et latest.log sont archives dans platform/build/smoke/<version>.
#
# Le jeu tourne sur un bureau Windows dedie (CreateDesktop), pas sur le votre : aucune fenetre ne s'ouvre chez vous et
# le smoke ne depend pas du focus. Mesure sur 1.20.4 et 1.21.11 : avec la fenetre derriere une autre application,
# l'ecran titre n'arrive qu'apres un clic sur la fenetre du jeu (3 a 6 minutes d'attente).
# Tous les process lances (cmd, Gradle, JVM du jeu) sont dans un objet Job : fin du script ou delai = tout est tue, rien d'autre.
#
# Pour regarder le jeu : `gradlew -p platform :<version>:runClient` (sur votre bureau, donc soumis au focus).
# usage : scripts/smoke-matrix.ps1 -Version 1.16.5 [-TimeoutSec 900]
# code de sortie : 0 vert, 1 rouge, 2 delai depasse
param([Parameter(Mandatory = $true)][string]$Version, [int]$TimeoutSec = 900)

$root = Split-Path -Parent $PSScriptRoot
$ev = Join-Path $root "platform\build\smoke\$Version"
$log = Join-Path $ev "gradle.log"
New-Item -ItemType Directory -Force $ev | Out-Null
Remove-Item $log, "$log.err", (Join-Path $ev "*") -Recurse -ErrorAction SilentlyContinue

if (-not ('SmokeProc' -as [type])) {
    # C# 5 (Add-Type de Windows PowerShell 5.1) : pas de =>, ?. ni interpolation
    Add-Type -TypeDefinition @"
using System; using System.ComponentModel; using System.Runtime.InteropServices; using System.Text;
public sealed class SmokeProc : IDisposable {
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct STARTUPINFO { public int cb; public string lpReserved, lpDesktop, lpTitle; public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags; public short wShowWindow, cbReserved2; public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError; }
    [StructLayout(LayoutKind.Sequential)] struct PROCESS_INFORMATION { public IntPtr hProcess, hThread; public int dwProcessId, dwThreadId; }
    [StructLayout(LayoutKind.Sequential)] struct JOB_BASIC { public long PerProcessUserTimeLimit, PerJobUserTimeLimit; public uint LimitFlags; public UIntPtr MinWs, MaxWs; public uint ActiveProcessLimit; public UIntPtr Affinity; public uint PriorityClass, SchedulingClass; }
    [StructLayout(LayoutKind.Sequential)] struct IO_COUNTERS { public ulong A, B, C, D, E, F; }
    [StructLayout(LayoutKind.Sequential)] struct JOB_EXT { public JOB_BASIC Basic; public IO_COUNTERS Io; public UIntPtr ProcMem, JobMem, PeakProc, PeakJob; }
    [DllImport("user32.dll", SetLastError = true, CharSet = CharSet.Unicode)] static extern IntPtr CreateDesktopW(string name, IntPtr dev, IntPtr devmode, int flags, uint access, IntPtr sa);
    [DllImport("user32.dll", SetLastError = true)] static extern bool CloseDesktop(IntPtr h);
    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)] static extern bool CreateProcessW(string app, StringBuilder cmd, IntPtr pa, IntPtr ta, bool inherit, uint flags, IntPtr env, string cwd, ref STARTUPINFO si, out PROCESS_INFORMATION pi);
    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)] static extern IntPtr CreateJobObjectW(IntPtr sa, string name);
    [DllImport("kernel32.dll", SetLastError = true)] static extern bool SetInformationJobObject(IntPtr job, int cls, IntPtr info, int len);
    [DllImport("kernel32.dll", SetLastError = true)] static extern bool AssignProcessToJobObject(IntPtr job, IntPtr proc);
    [DllImport("kernel32.dll")] static extern uint ResumeThread(IntPtr h);
    [DllImport("kernel32.dll")] static extern uint WaitForSingleObject(IntPtr h, uint ms);
    [DllImport("kernel32.dll")] static extern bool GetExitCodeProcess(IntPtr h, out uint code);
    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);

    IntPtr desktop, job, process;

    // Le process naît suspendu, entre dans le Job, puis démarre : aucun fils n'y échappe.
    public static SmokeProc Start(string commandLine, string workDir, string desktopName) {
        SmokeProc r = new SmokeProc();
        r.desktop = CreateDesktopW(desktopName, IntPtr.Zero, IntPtr.Zero, 0, 0x10000000, IntPtr.Zero);
        if (r.desktop == IntPtr.Zero) throw new Win32Exception();
        r.job = CreateJobObjectW(IntPtr.Zero, null);
        JOB_EXT ext = new JOB_EXT();
        ext.Basic.LimitFlags = 0x2000; // JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        int len = Marshal.SizeOf(typeof(JOB_EXT));
        IntPtr buf = Marshal.AllocHGlobal(len);
        Marshal.StructureToPtr(ext, buf, false);
        bool ok = SetInformationJobObject(r.job, 9, buf, len);
        Marshal.FreeHGlobal(buf);
        if (!ok) throw new Win32Exception();
        STARTUPINFO si = new STARTUPINFO();
        si.cb = Marshal.SizeOf(typeof(STARTUPINFO));
        si.lpDesktop = "WinSta0\\" + desktopName;
        PROCESS_INFORMATION pi;
        // 0x4 CREATE_SUSPENDED, 0x08000000 CREATE_NO_WINDOW
        if (!CreateProcessW(null, new StringBuilder(commandLine), IntPtr.Zero, IntPtr.Zero, false, 0x4 | 0x08000000, IntPtr.Zero, workDir, ref si, out pi)) throw new Win32Exception();
        if (!AssignProcessToJobObject(r.job, pi.hProcess)) throw new Win32Exception();
        ResumeThread(pi.hThread);
        CloseHandle(pi.hThread);
        r.process = pi.hProcess;
        return r;
    }

    public bool WaitExit(int ms) { return WaitForSingleObject(process, (uint)ms) == 0; }
    public uint ExitCode { get { uint c; GetExitCodeProcess(process, out c); return c; } }

    // Fermer le Job tue tout l'arbre ; le bureau se ferme ensuite, une fois ses process partis.
    public void Dispose() {
        if (job != IntPtr.Zero) { CloseHandle(job); job = IntPtr.Zero; }
        if (process != IntPtr.Zero) { WaitForSingleObject(process, 10000); CloseHandle(process); process = IntPtr.Zero; }
        if (desktop != IntPtr.Zero) { CloseDesktop(desktop); desktop = IntPtr.Zero; }
    }
}
"@
}

$gradlew = Join-Path $root "gradlew.bat"
$gradleArgs = "-p platform :${Version}:runClient -Pskidded.smoke --console=plain --no-daemon"
$cmdLine = "`"$env:ComSpec`" /d /s /c `"`"$gradlew`" $gradleArgs > `"$log`" 2> `"$log.err`"`""
$proc = [SmokeProc]::Start($cmdLine, $root, "skidded-smoke-$PID")

try {
    $deadline = (Get-Date).AddSeconds($TimeoutSec); $verdict = $null; $renderLine = $null
    while (-not $proc.WaitExit(3000)) {
        $txt = Get-Content $log -Raw -ErrorAction SilentlyContinue
        if ($txt -match "Minecraft has crashed|A mod crashed on startup|---- Minecraft Crash Report ----") { $verdict = 1; Start-Sleep -Seconds 4; break }
        if ((Get-Date) -gt $deadline) { $verdict = 2; break }
    }
    if ($null -eq $verdict) {
        $txt = Get-Content $log -Raw -ErrorAction SilentlyContinue
        $reached = ($txt -match "\[skidded-smoke\] menu") -and ($txt -match "\[skidded-smoke\] packet-port connected=false")
        $m = [regex]::Match($txt, "\[skidded-smoke\] render (rect=ok text-pixels=\d+ text-other=0 text-hash=[0-9a-f]+ ok)")
        if ($m.Success) { $renderLine = $m.Groups[1].Value; Set-Content (Join-Path $ev "render.txt") $renderLine -Encoding ascii }
        # [^\r\n]* : une ligne entiere ; le "ok" final est la seule issue verte (KO sinon), errors=0 et ticked=yes sont exiges
        $mx = [regex]::Match($txt, "\[skidded-smoke\] (mixins [^\r\n]* ok)(\r|\n|$)")
        $md = [regex]::Match($txt, "\[skidded-smoke\] (modules version=[^\r\n]* errors=0 ticked=yes ok)(\r|\n|$)")
        $mc = [regex]::Match($txt, "\[skidded-smoke\] (chat-in received=1 ok)(\r|\n|$)")
        $mi = [regex]::Match($txt, "\[skidded-smoke\] (host input=ok idle=ok)(\r|\n|$)")
        if ($mx.Success -and $mc.Success -and $mi.Success -and $md.Success) { Set-Content (Join-Path $ev "modules.txt") @($mx.Groups[1].Value, $mc.Groups[1].Value, $mi.Groups[1].Value, $md.Groups[1].Value) -Encoding ascii }
        $verdict = $(if ($proc.ExitCode -eq 0 -and $reached -and $m.Success -and $mx.Success -and $mc.Success -and $mi.Success -and $md.Success) { 0 } else { 1 })
    }
} finally {
    $proc.Dispose()
}

$run = Join-Path $root "platform\versions\$Version\run"
Copy-Item (Join-Path $run "logs\latest.log") $ev -ErrorAction SilentlyContinue
Copy-Item (Join-Path $run "crash-reports\*") $ev -ErrorAction SilentlyContinue
"verdict=$verdict (0 vert, 1 rouge, 2 delai) : $Version : render $renderLine : $(if (Test-Path (Join-Path $ev 'modules.txt')) { 'mixins+modules ok' } else { 'mixins/modules absents' }) : $ev" | Tee-Object -FilePath (Join-Path $ev "verdict.txt")
exit $verdict
