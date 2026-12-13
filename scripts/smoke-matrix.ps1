# Smoke test of one version of the matrix (platform/, docs/p3-matrix.md): runs `runClient` with -Pskidded.smoke; the mod
# requests a normal game shutdown after the title screen (SmokeMarker). Green = exit 0 AND the seven lines
# "[skidded-smoke] menu", "[skidded-smoke] packet-port connected=false" (the version's host loads and answers outside a
# game), "[skidded-smoke] render rect=ok ... ok" (render probe: exact rectangle, white/black text, read from the
# framebuffer), "[skidded-smoke] mixins ... ok" (every mixin target loads), "[skidded-smoke] chat-in received=1
# ok" (a chat message reaches the modules once: the incoming chat hook is applied), "[skidded-smoke] host
# input=ok idle=ok" (a key held by the host reads as held then released; outside a game each read answers "nothing"
# instead of throwing) and "[skidded-smoke] modules ... errors=0
# ticked=yes ok" (the manager enables the modules that their range and the host allow, refuses the others, and the game
# ticks). The render line is written to render.txt: the same text must come out on every version. The last four
# are written to modules.txt: specific to each version, compared by the gate with docs/p3-gate/modules-<version>.txt.
# The log, crash reports and latest.log are archived in platform/build/smoke/<version>.
#
# The game runs on a dedicated Windows desktop (CreateDesktop), not yours: no window opens on your side and the
# smoke test does not depend on focus. Measured on 1.20.4 and 1.21.11: with the window behind another application,
# the title screen only arrives after a click on the game window (3 to 6 minutes of waiting).
# Every process started (cmd, Gradle, the game's JVM) is in a Job object: end of script or timeout = everything is killed, nothing else.
#
# To watch the game: `gradlew -p platform :<version>:runClient` (on your desktop, hence subject to focus).
# usage: scripts/smoke-matrix.ps1 -Version 1.16.5 [-TimeoutSec 900]
# exit code: 0 green, 1 red, 2 timeout
param([Parameter(Mandatory = $true)][string]$Version, [int]$TimeoutSec = 900, [string]$ExtraMods = "")

$root = Split-Path -Parent $PSScriptRoot
$tag = if ($ExtraMods) { "$Version-extra" } else { $Version }   # an experiment never overwrites the evidence the gate reads
$ev = Join-Path $root "platform\build\smoke\$tag"
$log = Join-Path $ev "gradle.log"
New-Item -ItemType Directory -Force $ev | Out-Null
Remove-Item $log, "$log.err", (Join-Path $ev "*") -Recurse -ErrorAction SilentlyContinue
$started = Get-Date

if (-not ('SmokeProc' -as [type])) {
    # C# 5 (Add-Type of Windows PowerShell 5.1): no =>, ?. or interpolation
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
    [DllImport("kernel32.dll")] static extern bool TerminateProcess(IntPtr h, uint code);

    IntPtr desktop, job, process;

    // Releases what is already open (desktop, Job) before reporting a Win32 failure.
    Win32Exception Fail() { int e = Marshal.GetLastWin32Error(); Dispose(); return new Win32Exception(e); }

    // The process is born suspended, joins the Job, then starts: no child escapes it.
    public static SmokeProc Start(string commandLine, string workDir, string desktopName) {
        SmokeProc r = new SmokeProc();
        r.desktop = CreateDesktopW(desktopName, IntPtr.Zero, IntPtr.Zero, 0, 0x10000000, IntPtr.Zero);
        if (r.desktop == IntPtr.Zero) throw r.Fail();
        r.job = CreateJobObjectW(IntPtr.Zero, null);
        if (r.job == IntPtr.Zero) throw r.Fail();
        JOB_EXT ext = new JOB_EXT();
        ext.Basic.LimitFlags = 0x2000; // JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        int len = Marshal.SizeOf(typeof(JOB_EXT));
        IntPtr buf = Marshal.AllocHGlobal(len);
        Marshal.StructureToPtr(ext, buf, false);
        bool ok = SetInformationJobObject(r.job, 9, buf, len);
        Marshal.FreeHGlobal(buf);
        if (!ok) throw r.Fail();
        STARTUPINFO si = new STARTUPINFO();
        si.cb = Marshal.SizeOf(typeof(STARTUPINFO));
        si.lpDesktop = "WinSta0\\" + desktopName;
        PROCESS_INFORMATION pi;
        // 0x4 CREATE_SUSPENDED, 0x08000000 CREATE_NO_WINDOW
        if (!CreateProcessW(null, new StringBuilder(commandLine), IntPtr.Zero, IntPtr.Zero, false, 0x4 | 0x08000000, IntPtr.Zero, workDir, ref si, out pi)) throw r.Fail();
        r.process = pi.hProcess;
        // outside the Job, the suspended process would outlive the script: kill it
        if (!AssignProcessToJobObject(r.job, pi.hProcess)) { Win32Exception ex = new Win32Exception(Marshal.GetLastWin32Error()); TerminateProcess(pi.hProcess, 1); CloseHandle(pi.hThread); r.Dispose(); throw ex; }
        ResumeThread(pi.hThread);
        CloseHandle(pi.hThread);
        r.process = pi.hProcess;
        return r;
    }

    public bool WaitExit(int ms) { return WaitForSingleObject(process, (uint)ms) == 0; }
    public uint ExitCode { get { uint c; GetExitCodeProcess(process, out c); return c; } }

    // Closing the Job kills the whole tree; the desktop closes afterwards, once its processes are gone.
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
if ($ExtraMods) { $gradleArgs += " -Pskidded.extraMods=$ExtraMods" }
$cmdLine = "`"$env:ComSpec`" /d /s /c `"`"$gradlew`" $gradleArgs > `"$log`" 2> `"$log.err`"`""
$proc = $null; $verdict = $null; $renderLine = $null
try {
    $proc = [SmokeProc]::Start($cmdLine, $root, "skidded-smoke-$PID")
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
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
        # [^\r\n]* : a whole line; the final "ok" is the only green outcome (KO otherwise), errors=0 and ticked=yes are required
        $mx = [regex]::Match($txt, "\[skidded-smoke\] (mixins [^\r\n]* ok)(\r|\n|$)")
        $md = [regex]::Match($txt, "\[skidded-smoke\] (modules version=[^\r\n]* errors=0 ticked=yes ok)(\r|\n|$)")
        $mc = [regex]::Match($txt, "\[skidded-smoke\] (chat-in received=1 ok)(\r|\n|$)")
        $mi = [regex]::Match($txt, "\[skidded-smoke\] (host input=ok idle=ok)(\r|\n|$)")
        if ($mx.Success -and $mc.Success -and $mi.Success -and $md.Success) { Set-Content (Join-Path $ev "modules.txt") @($mx.Groups[1].Value, $mc.Groups[1].Value, $mi.Groups[1].Value, $md.Groups[1].Value) -Encoding ascii }
        $verdict = $(if ($proc.ExitCode -eq 0 -and $reached -and $m.Success -and $mx.Success -and $mc.Success -and $mi.Success -and $md.Success) { 0 } else { 1 })
    }
} catch {
    # start failure (desktop, Job, process) or a broken step: red with the reason, never a missing verdict
    $verdict = 1
    "smoke-matrix error: $($_.Exception.Message)" | Set-Content (Join-Path $ev "error.txt") -Encoding ascii
    Write-Warning "smoke-matrix error: $($_.Exception.Message)"
} finally {
    if ($null -ne $proc) { $proc.Dispose() }
}

$run = Join-Path $root "platform\versions\$Version\run"
# only what this run wrote: the run folder keeps the crash reports of earlier runs
Get-ChildItem (Join-Path $run "logs\latest.log"), (Join-Path $run "crash-reports\*") -File -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTime -ge $started } | Copy-Item -Destination $ev -ErrorAction SilentlyContinue
"verdict=$verdict (0 green, 1 red, 2 timeout) : $Version : render $renderLine : $(if (Test-Path (Join-Path $ev 'modules.txt')) { 'mixins+modules ok' } else { 'mixins/modules missing' }) : $ev" | Tee-Object -FilePath (Join-Path $ev "verdict.txt")
exit $verdict
