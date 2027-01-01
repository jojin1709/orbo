#requires -Version 5.1
<#
.SYNOPSIS
Boot the Orbo OS arm64 GSI with upstream qemu-system-aarch64 (TCG) and verify it over ADB.

.DESCRIPTION
Runs the free, software-emulated arm64 QEMU boot harness:

  - QEMU: -M virt -cpu cortex-a72 -accel tcg,thread=multi
  - VirtIO block: system (Orbo GSI), vendor (derived AOSP arm64), userdata, metadata
  - VirtIO GPU, keyboard, tablet, net (hostfwd tcp:127.0.0.1:<AdbPort>-:5555, loopback only)
  - Serial log: <VmDir>\serial.log; serial console also on 127.0.0.1:<SerialPort>
  - Verification over ADB (-s localhost:<AdbPort>): properties, HOME resolver,
    cmd overlay list and a PNG screenshot.

EXPERIMENTAL / not yet a verified boot: the current derived vendor image
reaches ANGLE/SwiftShader RenderEngine startup, but SurfaceFlinger still
aborts because the stock ranchu composer3 HAL needs the emulator goldfish
pipe that upstream QEMU does not provide; the guest ADB policy route is also
still being worked on. Do not treat this script as proof of boot until its
report shows all checks PASS.

The harness is a software-emulated bring-up aid, not a hardware or golden
emulator image. TCG boot is slow (roughly 10+ minutes to SurfaceFlinger on a
desktop CPU).

.PARAMETER VmDir
Directory holding the prepared companion images (kernel-Image, ramdisk-orbo.cpio,
system-boot.img, vendor-boot.img, userdata.img, metadata.img) plus adb-home\.
Default: $env:ORBO_ARM64_VM or E:\dev\orbo-arm64-vm.

.PARAMETER Fresh
Recreate blank ext4 metadata.img (16 MiB) and userdata.img (2048 MiB) via WSL
before starting (needed for a clean first boot).

.PARAMETER NoLaunch
Do not start QEMU; only wait for / verify the already running VM.

.PARAMETER NoWait
Start QEMU and exit without waiting for ADB verification.

.PARAMETER StopAfter
Stop the harness QEMU process after verification (default keeps it running).

.PARAMETER KeepAdbServer
Keep the isolated ADB server used for verification running (default kills it).

.EXAMPLE
powershell -NoProfile -ExecutionPolicy Bypass -File .\boot-arm64-qemu.ps1 -Fresh
#>
[CmdletBinding()]
param(
    [string]$VmDir = $(if ($env:ORBO_ARM64_VM) { $env:ORBO_ARM64_VM } else { 'E:\dev\orbo-arm64-vm' }),
    [string]$QemuExe = $(if ($env:ORBO_QEMU) { $env:ORBO_QEMU } else { 'E:\dev\qemu\qemu-system-aarch64.exe' }),
    [string]$AdbExe = '',
    [string]$WslDistro = 'Ubuntu-24.04',
    [int]$AdbPort = 5556,
    [int]$SerialPort = 15557,
    [int]$AdbServerPort = 15037,
    [int]$Cpus = 4,
    [int]$MemoryMiB = 4096,
    [int]$BootTimeoutSeconds = 1800,
    [string]$ScreenshotPath = 'E:\dev\temp\orbo-gsi-arm64-boot.png',
    [string]$ReportPath = 'E:\dev\temp\orbo-gsi-arm64-boot-report.txt',
    [switch]$Fresh,
    [switch]$NoLaunch,
    [switch]$NoWait,
    [switch]$StopAfter,
    [switch]$KeepAdbServer
)

$ErrorActionPreference = 'Stop'
$script:BootArgs = 'console=ttyAMA0,115200 earlycon=pl011,0x09000000 loglevel=7 printk.devkmsg=on ' +
    'androidboot.hardware=ranchu androidboot.selinux=permissive androidboot.qemu=1 ' +
    'androidboot.qemu.avd_name=orbo-arm64 androidboot.hardwareegl=angle ' +
    'androidboot.hardware.vulkan=swiftshader androidboot.debuggable=1 ' +
    'androidboot.veritymode=disabled androidboot.serialno=EMULATOR_ORBO_ARM64 ' +
    'androidboot.bootloader=unknown androidboot.baseband=unknown ' +
    'androidboot.debug.sf.nobootanimation=1 androidboot.opengles.version=196610 ' +
    'androidboot.qemu.cpuvulkan.version=4206592'

function Write-Step([string]$Message) {
    Write-Host ("[boot-arm64-qemu] " + $Message)
}

function Resolve-Adb {
    if ($AdbExe) {
        if (-not (Test-Path -LiteralPath $AdbExe)) { throw "ADB executable not found: $AdbExe" }
        return (Resolve-Path -LiteralPath $AdbExe).Path
    }
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') }
    if ($env:ANDROID_SDK_ROOT) { $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe') }
    $candidates += 'E:\dev\android-sdk\platform-tools\adb.exe'
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c)) { return $c }
    }
    throw 'adb.exe not found. Pass -AdbExe or set ANDROID_HOME.'
}

function Convert-ToWslPath([string]$WinPath) {
    $full = [System.IO.Path]::GetFullPath($WinPath)
    if ($full -notmatch '^([A-Za-z]):\\(.*)$') { throw "Path is not on a drive: $WinPath" }
    $drive = $Matches[1].ToLowerInvariant()
    $rest = $Matches[2].Replace('\', '/')
    return "/mnt/$drive/$rest"
}

function Reset-StateImages {
    Write-Step "Recreating blank metadata.img and userdata.img via WSL ($WslDistro)"
    $wslVm = Convert-ToWslPath $VmDir
    $script = "set -e; cd '$wslVm'; rm -f metadata.img userdata.img; " +
        "truncate -s 16M metadata.img; truncate -s 2048M userdata.img; " +
        "/sbin/mke2fs -q -t ext4 -F -L metadata metadata.img; " +
        "/sbin/mke2fs -q -t ext4 -F -L userdata userdata.img"
    & wsl.exe -d $WslDistro --exec bash -c $script
    if ($LASTEXITCODE -ne 0) { throw "Failed to recreate metadata.img/userdata.img via WSL (exit $LASTEXITCODE)" }
}

function Stop-HarnessQemu {
    $pidFile = Join-Path $VmDir 'qemu.pid'
    if (-not (Test-Path -LiteralPath $pidFile)) { return }
    $oldPid = 0
    if (-not [int]::TryParse((Get-Content -LiteralPath $pidFile -Raw).Trim(), [ref]$oldPid)) { return }
    $proc = Get-Process -Id $oldPid -ErrorAction SilentlyContinue
    if ($proc -and $proc.ProcessName -like 'qemu-system-aarch64*') {
        Write-Step "Stopping previous harness QEMU pid=$oldPid"
        Stop-Process -Id $oldPid -Force -ErrorAction SilentlyContinue
        try { Wait-Process -Id $oldPid -Timeout 15 -ErrorAction SilentlyContinue } catch { }
        Start-Sleep -Milliseconds 500
    }
    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
}

function Start-HarnessQemu {
    if (Get-NetTCPConnection -State Listen -LocalPort $AdbPort -ErrorAction SilentlyContinue) {
        throw "TCP port $AdbPort is already in use; stop the other process or pass -AdbPort."
    }
    if (Get-NetTCPConnection -State Listen -LocalPort $SerialPort -ErrorAction SilentlyContinue) {
        throw "TCP port $SerialPort is already in use; pass -SerialPort."
    }
    $serialLog = Join-Path $VmDir 'serial.log'
    Remove-Item -LiteralPath $serialLog -ErrorAction SilentlyContinue
    $stdoutLog = Join-Path $VmDir 'qemu-stdout.log'
    $stderrLog = Join-Path $VmDir 'qemu-stderr.log'

    $argList = @(
        '-M', 'virt', '-cpu', 'cortex-a72', '-smp', "$Cpus", '-m', "$MemoryMiB",
        '-accel', 'tcg,thread=multi',
        '-kernel', ('"' + (Join-Path $VmDir 'kernel-Image') + '"'),
        '-initrd', ('"' + (Join-Path $VmDir 'ramdisk-orbo.cpio') + '"'),
        '-append', ('"' + $BootArgs + '"'),
        '-drive', ('if=none,file="' + (Join-Path $VmDir 'system-boot.img') + '",format=raw,id=sys'),
        '-device', 'virtio-blk-pci,drive=sys',
        '-drive', ('if=none,file="' + (Join-Path $VmDir 'vendor-boot.img') + '",format=raw,id=vendor'),
        '-device', 'virtio-blk-pci,drive=vendor',
        '-drive', ('if=none,file="' + (Join-Path $VmDir 'userdata.img') + '",format=raw,id=userdata'),
        '-device', 'virtio-blk-pci,drive=userdata',
        '-drive', ('if=none,file="' + (Join-Path $VmDir 'metadata.img') + '",format=raw,id=metadata'),
        '-device', 'virtio-blk-pci,drive=metadata',
        '-device', 'virtio-gpu-pci',
        '-device', 'virtio-keyboard-pci',
        '-device', 'virtio-tablet-pci',
        # Bind the ADB forward on loopback only: never expose the guest's
        # (root-capable, developer-build) ADB port to the LAN.
        '-netdev', "user,id=net0,hostfwd=tcp:127.0.0.1:${AdbPort}-:5555",
        '-device', 'virtio-net-pci,netdev=net0',
        '-chardev', ('socket,id=ser0,host=127.0.0.1,port=' + $SerialPort + ',server=on,wait=off,logfile="' + $serialLog + '"'),
        '-serial', 'chardev:ser0',
        '-display', 'none', '-monitor', 'none', '-no-reboot'
    )
    $argString = $argList -join ' '
    $p = Start-Process -FilePath $QemuExe -ArgumentList $argString -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
    Set-Content -LiteralPath (Join-Path $VmDir 'qemu.pid') -Value $p.Id -Encoding ASCII
    Start-Sleep -Seconds 3
    if ($p.HasExited) {
        $err = ''
        if (Test-Path -LiteralPath $stderrLog) { $err = (Get-Content -LiteralPath $stderrLog -ErrorAction SilentlyContinue | Select-Object -First 20) -join "`n" }
        throw "QEMU exited immediately (code $($p.ExitCode)): $err"
    }
    Write-Step "Started QEMU pid=$($p.Id); serial.log=$(Join-Path $VmDir 'serial.log')"
    return $p
}

function Invoke-Adb {
    param([string[]]$Arguments, [switch]$AllowFailure)
    $oldPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $lines = @(& $AdbExe -P $AdbServerPort @Arguments 2>&1 | ForEach-Object { "$_" })
    $code = $LASTEXITCODE
    $ErrorActionPreference = $oldPref
    $text = ($lines -join "`n").Trim()
    if ($code -ne 0 -and -not $AllowFailure) {
        throw "adb $($Arguments -join ' ') failed (exit $code): $text"
    }
    return [pscustomobject]@{ ExitCode = $code; Output = $text }
}

function Wait-DeviceOnline {
    $serial = "localhost:$AdbPort"
    $deadline = (Get-Date).AddSeconds($BootTimeoutSeconds)
    $lastReport = Get-Date
    $connected = $false
    while ((Get-Date) -lt $deadline) {
        $state = (Invoke-Adb -Arguments @('-s', $serial, 'get-state') -AllowFailure).Output
        if ($state -eq 'device') { return }
        if (-not $connected) {
            $c = Invoke-Adb -Arguments @('connect', $serial) -AllowFailure
            $connected = ($c.Output -match 'connected to|already connected')
        }
        if (((Get-Date) - $lastReport).TotalSeconds -ge 30) {
            $lastReport = Get-Date
            Write-Step ("waiting for ADB device {0} (state='{1}', serial size={2} bytes)" -f $serial, $state, (Get-Item -LiteralPath (Join-Path $VmDir 'serial.log') -ErrorAction SilentlyContinue).Length)
        }
        Start-Sleep -Seconds 5
    }
    $serialLog = Join-Path $VmDir 'serial.log'
    $tail = @()
    if (Test-Path -LiteralPath $serialLog) { $tail = Get-Content -LiteralPath $serialLog -Tail 25 -ErrorAction SilentlyContinue }
    throw ("ADB device did not come online within {0}s. Serial tail:`n{1}" -f $BootTimeoutSeconds, ($tail -join "`n"))
}

function Wait-BootCompleted {
    $serial = "localhost:$AdbPort"
    $deadline = (Get-Date).AddSeconds($BootTimeoutSeconds)
    $lastReport = Get-Date
    while ((Get-Date) -lt $deadline) {
        $v = (Invoke-Adb -Arguments @('-s', $serial, 'shell', 'getprop sys.boot_completed') -AllowFailure).Output.Trim()
        if ($v -eq '1') { return }
        if (((Get-Date) - $lastReport).TotalSeconds -ge 30) {
            $lastReport = Get-Date
            Write-Step "waiting for sys.boot_completed=1 (currently '$v')"
        }
        Start-Sleep -Seconds 10
    }
    throw "sys.boot_completed did not become 1 within $BootTimeoutSeconds seconds (boot still in progress under TCG?)"
}

function Get-Shell([string]$Command) {
    $serial = "localhost:$AdbPort"
    $r = Invoke-Adb -Arguments @('-s', $serial, 'shell', $Command) -AllowFailure
    return $r.Output.Trim()
}

# --- main -------------------------------------------------------------------

if (-not (Test-Path -LiteralPath $VmDir)) { throw "VM directory not found: $VmDir" }
if (-not (Test-Path -LiteralPath $QemuExe)) { throw "qemu-system-aarch64 not found: $QemuExe" }
$AdbExe = Resolve-Adb
Write-Step "QEMU: $QemuExe"
Write-Step "ADB:  $AdbExe"
Write-Step "VM:   $VmDir"

$required = @('kernel-Image', 'ramdisk-orbo.cpio', 'system-boot.img', 'vendor-boot.img', 'userdata.img', 'metadata.img')
$missing = @($required | Where-Object { -not (Test-Path -LiteralPath (Join-Path $VmDir $_)) })
if ($missing.Count -gt 0) {
    throw ("Missing companion image(s) in {0}: {1}. Prepare them as described in os/vendor-orbo/README.md (arm64 QEMU harness)." -f $VmDir, ($missing -join ', '))
}

if ($Fresh) { Reset-StateImages }

$qemuProc = $null
if (-not $NoLaunch) {
    Stop-HarnessQemu
    $qemuProc = Start-HarnessQemu
    if ($NoWait) {
        Write-Step "Started; not waiting (-NoWait)."
        return
    }
} else {
    Write-Step "Not launching QEMU (-NoLaunch); verifying existing instance."
}

# ADB keys are embedded in the vendor image as /vendor/etc/orbo-adbkey.pub and
# copied to /data/misc/adb/adb_keys at post-fs-data; point the isolated ADB
# server at the matching private key (never stored in git).
$adbHome = Join-Path $VmDir 'adb-home'
if (-not (Test-Path -LiteralPath (Join-Path $adbHome 'adbkey'))) {
    throw "ADB private key not found: $adbHome\adbkey. The vendor image's /vendor/etc/orbo-adbkey.pub must match $adbHome\adbkey.pub."
}
$env:ADB_VENDOR_KEYS = $adbHome
$env:ANDROID_USER_HOME = $adbHome
$env:HOME = $adbHome

$oldPref = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& $AdbExe -P $AdbServerPort kill-server *> $null
& $AdbExe -P $AdbServerPort start-server *> $null
$ErrorActionPreference = $oldPref

$exitCode = 0
$report = New-Object System.Collections.Generic.List[string]
try {
    Write-Step "Waiting for ADB device localhost:$AdbPort (timeout ${BootTimeoutSeconds}s; TCG boot is slow)..."
    Wait-DeviceOnline
    Write-Step "ADB online; waiting for sys.boot_completed=1..."
    Wait-BootCompleted
    Write-Step "sys.boot_completed=1; collecting verification evidence"

    $props = [ordered]@{}
    foreach ($name in @(
        'ro.build.version.release', 'ro.build.version.sdk', 'ro.build.version.incremental',
        'ro.build.fingerprint', 'ro.product.device', 'ro.product.model', 'ro.orbo.version',
        'ro.orbo.os.version', 'ro.orbo.os.variant', 'ro.vndk.version', 'ro.hardware',
        'ro.hardware.egl', 'ro.hardware.vulkan', 'ro.hardware.gralloc',
        'ro.crypto.state', 'ro.crypto.type', 'sys.boot_completed', 'service.adb.tcp.port'
    )) {
        $props[$name] = Get-Shell "getprop $name"
    }

    $homeRaw = Get-Shell 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME'
    $homeComponent = ''
    foreach ($line in ($homeRaw -split "`r?`n")) {
        $t = $line.Trim()
        if ($t -match '^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$') { $homeComponent = $t }
    }
    $overlayRaw = Get-Shell 'cmd overlay list'
    $overlayLines = @($overlayRaw -split "`r?`n" | Where-Object { $_ -match 'orbo' })
    $packagesRaw = Get-Shell 'pm list packages | grep -i orbo'
    $packageLines = @($packagesRaw -split "`r?`n" | Where-Object { $_.Trim() })

    $shotDir = Split-Path -Parent $ScreenshotPath
    if ($shotDir -and -not (Test-Path -LiteralPath $shotDir)) { New-Item -ItemType Directory -Path $shotDir -Force | Out-Null }
    Remove-Item -LiteralPath $ScreenshotPath -ErrorAction SilentlyContinue
    $null = Invoke-Adb -Arguments @('-s', "localhost:$AdbPort", 'shell', 'screencap -p /data/local/tmp/orbo-boot.png')
    $pull = Invoke-Adb -Arguments @('-s', "localhost:$AdbPort", 'pull', '/data/local/tmp/orbo-boot.png', $ScreenshotPath) -AllowFailure
    $null = Invoke-Adb -Arguments @('-s', "localhost:$AdbPort", 'shell', 'rm -f /data/local/tmp/orbo-boot.png') -AllowFailure

    $shotOk = $false
    $shotSize = 0
    if (Test-Path -LiteralPath $ScreenshotPath) {
        $shotSize = (Get-Item -LiteralPath $ScreenshotPath).Length
        $fs = [System.IO.File]::OpenRead($ScreenshotPath)
        try {
            $magic = New-Object byte[] 8
            $n = $fs.Read($magic, 0, 8)
            $shotOk = ($n -eq 8 -and $magic[0] -eq 0x89 -and $magic[1] -eq 0x50 -and $magic[2] -eq 0x4E -and $magic[3] -eq 0x47)
        } finally { $fs.Close() }
    }

    $checks = [ordered]@{
        'sys.boot_completed == 1' = ($props['sys.boot_completed'] -eq '1')
        'default HOME is OrboLauncher' = ($homeComponent -match '^org\.orbo\.launcher/')
        'OrboThemeOverlay enabled' = (($overlayLines -join "`n") -match '\[x\].*org\.orbo\.overlay\.theme')
        'OrboSystemUiOverlay enabled' = (($overlayLines -join "`n") -match '\[x\].*org\.orbo\.overlay\.systemui')
        'screenshot is a PNG' = $shotOk
    }

    $report.Add("Orbo arm64 QEMU boot verification")
    $report.Add("time: " + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz'))
    $report.Add("qemu-exe: $QemuExe")
    $report.Add("vm-dir: $VmDir")
    $report.Add("serial-log: " + (Join-Path $VmDir 'serial.log'))
    $report.Add("adb-target: localhost:$AdbPort")
    $report.Add("")
    $report.Add("== properties ==")
    foreach ($k in $props.Keys) { $report.Add(("{0}={1}" -f $k, $props[$k])) }
    $report.Add("")
    $report.Add("== HOME resolution ==")
    $report.Add($homeRaw)
    $report.Add("component: $homeComponent")
    $report.Add("")
    $report.Add("== Orbo overlays (cmd overlay list, filtered) ==")
    if ($overlayLines.Count -gt 0) { $overlayLines | ForEach-Object { $report.Add($_) } } else { $report.Add('(no lines mentioning orbo)') }
    $report.Add("")
    $report.Add("== Orbo packages ==")
    if ($packageLines.Count -gt 0) { $packageLines | ForEach-Object { $report.Add($_) } } else { $report.Add('(none)') }
    $report.Add("")
    $report.Add("== screenshot ==")
    $report.Add("path: $ScreenshotPath")
    $report.Add("size: $shotSize bytes")
    $report.Add("pull: $($pull.Output)")
    $report.Add("")
    $report.Add("== checks ==")
    foreach ($k in $checks.Keys) {
        $report.Add(("[{0}] {1}" -f $(if ($checks[$k]) { 'PASS' } else { 'FAIL' }), $k))
        if (-not $checks[$k]) { $exitCode = 1 }
    }

    if ($ReportPath) {
        $reportDir = Split-Path -Parent $ReportPath
        if ($reportDir -and -not (Test-Path -LiteralPath $reportDir)) { New-Item -ItemType Directory -Path $reportDir -Force | Out-Null }
        Set-Content -LiteralPath $ReportPath -Value $report -Encoding UTF8
    }
    Write-Host ($report -join "`n")
    if ($ReportPath) { Write-Step "Report written to $ReportPath" }
} catch {
    Write-Host ("[boot-arm64-qemu] ERROR: " + $_.Exception.Message)
    $exitCode = 1
} finally {
    if (-not $KeepAdbServer) {
        $oldPref = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & $AdbExe -P $AdbServerPort kill-server *> $null
        $ErrorActionPreference = $oldPref
    }
    if ($StopAfter) { Stop-HarnessQemu }
}
exit $exitCode
