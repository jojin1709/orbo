#requires -Version 5.1
<#
.SYNOPSIS
    Build/stage the Orbo APKs for Stage 7b and validate the vendor/orbo kit.

.DESCRIPTION
    Default: builds all eight Orbo Gradle modules for the selected variant,
    copies the APKs into os/vendor/orbo/prebuilts/apk/, then runs the privacy
    and static validation checks.

    -SkipBuild : reuse the existing Gradle APK outputs (no Gradle run).
    -CheckOnly : no Gradle run and no copy; validate the APKs already staged
                 in prebuilts/apk/ plus the static kit files.

    Checks:
      * aapt2 dump permissions on all 8 APKs: INTERNET is declared ONLY by
        OrboStore and OrboLink; each app's android.* permission set matches
        the expected policy; package names match.
      * zipalign -c -p 4 and apksigner verify; JNI .so entries stored
        uncompressed (Soong preprocessed presigned APK rules).
      * Android.bp structure: 8 presigned/preprocessed imports, privileged
        launcher + overrides, gallery overrides, no Dialer/Messaging/
        DocumentsUI overrides, two product RRO modules.
      * orbo_gsi.mk packages, ro.orbo.* properties and no active redundant
        PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST entries.
      * Overlay manifests/resources parse and compile+link with aapt2
        against the SDK android.jar (static check, NOT a Soong/AOSP build).
      * local_manifests/orbo_treble.xml: vendor/orbo project and only the
        four safe remove-project entries.

    Never writes to C: (dot-sources E:\dev\set-orbo-env.ps1 when present;
    verification scratch files stay under E:\dev\temp).
#>
[CmdletBinding()]
param(
    [ValidateSet('debug', 'release')]
    [string]$Variant = 'debug',

    [switch]$SkipBuild,

    [switch]$CheckOnly,

    [switch]$Offline
)

Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'

# --- environment -----------------------------------------------------------
$envScript = 'E:\dev\set-orbo-env.ps1'
if (Test-Path -LiteralPath $envScript) {
    . $envScript
}

$KitRoot = $PSScriptRoot
$RepoRoot = (Resolve-Path -LiteralPath (Join-Path $KitRoot '..\..')).Path
if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot 'settings.gradle.kts'))) {
    throw "Repo root not found from $KitRoot (expected settings.gradle.kts under $RepoRoot)"
}

$TempRoot = $null
if ($env:TEMP -and $env:TEMP.StartsWith('E:', [System.StringComparison]::OrdinalIgnoreCase)) {
    $TempRoot = $env:TEMP
} elseif (Test-Path -LiteralPath 'E:\dev\temp') {
    $TempRoot = 'E:\dev\temp'
}
if (-not $TempRoot) {
    throw 'No E: temp directory. Dot-source E:\dev\set-orbo-env.ps1 first.'
}

$PrebuiltDir = Join-Path $KitRoot 'prebuilts\apk'
$OverlayRoot = Join-Path $KitRoot 'overlay'
$AndroidNs = 'http://schemas.android.com/apk/res/android'

# --- app table (privacy policy lives here) ---------------------------------
$Apps = @(
    [pscustomobject]@{
        Module = ':app'; GradleDir = 'app'; OutputBase = 'app'; ModuleName = 'OrboLauncher'; ApkName = 'OrboLauncher.apk';
        Package = 'org.orbo.launcher'; Privileged = $true;
        AndroidPermissions = @()
    },
    [pscustomobject]@{
        Module = ':notes'; GradleDir = 'apps\notes'; OutputBase = 'notes'; ModuleName = 'OrboNotes'; ApkName = 'OrboNotes.apk';
        Package = 'org.orbo.notes'; Privileged = $false;
        AndroidPermissions = @()
    },
    [pscustomobject]@{
        Module = ':files'; GradleDir = 'apps\files'; OutputBase = 'files'; ModuleName = 'OrboFiles'; ApkName = 'OrboFiles.apk';
        Package = 'org.orbo.files'; Privileged = $false;
        AndroidPermissions = @()
    },
    [pscustomobject]@{
        Module = ':gallery'; GradleDir = 'apps\gallery'; OutputBase = 'gallery'; ModuleName = 'OrboGallery'; ApkName = 'OrboGallery.apk';
        Package = 'org.orbo.gallery'; Privileged = $false;
        AndroidPermissions = @(
            'android.permission.READ_EXTERNAL_STORAGE',
            'android.permission.READ_MEDIA_IMAGES',
            'android.permission.READ_MEDIA_VIDEO'
        )
    },
    [pscustomobject]@{
        Module = ':dialer'; GradleDir = 'apps\dialer'; OutputBase = 'dialer'; ModuleName = 'OrboDialer'; ApkName = 'OrboDialer.apk';
        Package = 'org.orbo.dialer'; Privileged = $false;
        AndroidPermissions = @(
            'android.permission.READ_CALL_LOG',
            'android.permission.READ_CONTACTS'
        )
    },
    [pscustomobject]@{
        Module = ':messages'; GradleDir = 'apps\messages'; OutputBase = 'messages'; ModuleName = 'OrboMessages'; ApkName = 'OrboMessages.apk';
        Package = 'org.orbo.messages'; Privileged = $false;
        AndroidPermissions = @(
            'android.permission.READ_SMS'
        )
    },
    [pscustomobject]@{
        Module = ':store'; GradleDir = 'apps\store'; OutputBase = 'store'; ModuleName = 'OrboStore'; ApkName = 'OrboStore.apk';
        Package = 'org.orbo.store'; Privileged = $false;
        AndroidPermissions = @(
            'android.permission.INTERNET',
            'android.permission.REQUEST_INSTALL_PACKAGES'
        )
    },
    [pscustomobject]@{
        Module = ':link'; GradleDir = 'apps\link'; OutputBase = 'link'; ModuleName = 'OrboLink'; ApkName = 'OrboLink.apk';
        Package = 'org.orbo.link'; Privileged = $false;
        AndroidPermissions = @(
            'android.permission.INTERNET'
        )
    }
)

# --- check bookkeeping -----------------------------------------------------
$script:Checks = New-Object System.Collections.ArrayList
$script:Warnings = New-Object System.Collections.ArrayList

function Add-Check {
    param([string]$Name, [bool]$Pass, [string]$Detail = '')
    $null = $script:Checks.Add([pscustomobject]@{ Name = $Name; Pass = $Pass; Detail = $Detail })
    if ($Pass) {
        if ($Detail) { Write-Host ("[PASS] {0} - {1}" -f $Name, $Detail) -ForegroundColor Green }
        else { Write-Host ("[PASS] {0}" -f $Name) -ForegroundColor Green }
    } else {
        if ($Detail) { Write-Host ("[FAIL] {0} - {1}" -f $Name, $Detail) -ForegroundColor Red }
        else { Write-Host ("[FAIL] {0}" -f $Name) -ForegroundColor Red }
    }
}

function Add-Warning {
    param([string]$Message)
    $null = $script:Warnings.Add($Message)
}

function Invoke-Capture {
    param([string]$FilePath, [string[]]$Arguments)
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $raw = @(& $FilePath @Arguments 2>&1)
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $old
    }
    $lines = @()
    foreach ($item in $raw) {
        if ($null -ne $item) { $lines += $item.ToString() }
    }
    return [pscustomobject]@{ ExitCode = $code; Output = $lines }
}

function Get-BuildTool {
    param([string]$Name)
    $sdkRoots = @()
    foreach ($p in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, 'E:\dev\android-sdk')) {
        if ($p -and (Test-Path -LiteralPath $p) -and ($sdkRoots -notcontains $p)) { $sdkRoots += $p }
    }
    foreach ($sdk in $sdkRoots) {
        $btRoot = Join-Path $sdk 'build-tools'
        if (Test-Path -LiteralPath $btRoot) {
            $dirs = @(Get-ChildItem -LiteralPath $btRoot -Directory)
            $sorted = @($dirs | Sort-Object -Property @{
                Expression = {
                    $n = $_.Name -replace '[^0-9.].*$', ''
                    try { [version]$n } catch { [version]'0.0' }
                }
                Descending = $true
            })
            foreach ($d in $sorted) {
                $candidate = Join-Path $d.FullName $Name
                if (Test-Path -LiteralPath $candidate) { return $candidate }
            }
        }
    }
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

function Get-AndroidJar {
    param([string]$SdkRoot)
    $platforms = Join-Path $SdkRoot 'platforms'
    if (-not (Test-Path -LiteralPath $platforms)) { return $null }
    $dirs = @(Get-ChildItem -LiteralPath $platforms -Directory)
    $sorted = @($dirs | Sort-Object -Property @{
        Expression = {
            $n = $_.Name -replace '^android-', ''
            try { [version]$n } catch { [version]'0.0' }
        }
        Descending = $true
    })
    foreach ($d in $sorted) {
        $jar = Join-Path $d.FullName 'android.jar'
        if (Test-Path -LiteralPath $jar) { return $jar }
    }
    return $null
}

function Read-XmlFile {
    param([string]$Path)
    $doc = New-Object System.Xml.XmlDocument
    $doc.XmlResolver = $null
    $doc.Load($Path)
    return $doc
}

function Get-BpBlocks {
    param([string]$Path)
    $blocks = @()
    $lines = [System.IO.File]::ReadAllLines($Path, [System.Text.Encoding]::UTF8)
    $type = $null
    $buf = $null
    foreach ($line in $lines) {
        if ($null -eq $buf) {
            if ($line -match '^([A-Za-z_][A-Za-z0-9_]*)\s*\{\s*$') {
                $type = $Matches[1]
                $buf = New-Object System.Collections.ArrayList
            }
            continue
        }
        if ($line -match '^\}\s*$') {
            $text = (@($buf | ForEach-Object { "$_" }) -join "`n")
            $blocks += [pscustomobject]@{ Type = $type; Text = $text }
            $buf = $null
            $type = $null
        } else {
            $null = $buf.Add($line)
        }
    }
    return $blocks
}

function Get-MakeText {
    param([string]$Path)
    $lines = [System.IO.File]::ReadAllLines($Path, [System.Text.Encoding]::UTF8)
    $clean = @()
    foreach ($l in $lines) { $clean += ($l -replace '#.*$', '') }
    $joined = ($clean -join "`n")
    return ($joined -replace "\\\r?\n", ' ')
}

function Get-SourceApkPath {
    param($App)
    $outDir = Join-Path $RepoRoot (Join-Path $App.GradleDir ("build\outputs\apk\" + $Variant))
    if ($Variant -eq 'debug') {
        $candidate = Join-Path $outDir ($App.OutputBase + '-debug.apk')
        if (Test-Path -LiteralPath $candidate) { return $candidate }
        return $null
    }
    $signed = Join-Path $outDir ($App.OutputBase + '-release.apk')
    if (Test-Path -LiteralPath $signed) { return $signed }
    $unsigned = Join-Path $outDir ($App.OutputBase + '-release-unsigned.apk')
    if (Test-Path -LiteralPath $unsigned) {
        throw "Found only unsigned release APK $unsigned. presigned: true needs a signed release APK; configure release signing (keys stay offline) or use -Variant debug for validation."
    }
    return $null
}

function Test-OverlayManifest {
    param([string]$Label, [string]$RelativePath, [string]$ExpectedPackage, [string]$ExpectedTarget)
    $path = Join-Path $KitRoot $RelativePath
    try {
        $doc = Read-XmlFile -Path $path
    } catch {
        Add-Check ("Overlay manifest " + $Label) $false ("XML parse failed: " + $_.Exception.Message)
        return
    }
    $root = $doc.DocumentElement
    $overlays = @($doc.SelectNodes('/manifest/overlay'))
    $app = $doc.SelectSingleNode('/manifest/application')
    $pkg = $root.GetAttribute('package')
    $single = ($overlays.Count -eq 1)
    $target = ''
    $static = ''
    $priority = ''
    if ($single) {
        $target = $overlays[0].GetAttribute('targetPackage', $AndroidNs)
        $static = $overlays[0].GetAttribute('isStatic', $AndroidNs)
        $priority = $overlays[0].GetAttribute('priority', $AndroidNs)
    }
    $hasCode = ''
    if ($null -ne $app) { $hasCode = $app.GetAttribute('hasCode', $AndroidNs) }
    $ok = $single -and ($pkg -eq $ExpectedPackage) -and ($target -eq $ExpectedTarget) -and ($static -eq 'true') -and ($priority -eq '800') -and ($hasCode -eq 'false')
    Add-Check ("Overlay manifest " + $Label) $ok ("package=$pkg; targetPackage=$target; isStatic=$static; priority=$priority; hasCode=$hasCode")
}

function Get-XmlColor {
    param([string]$Path, [string]$Name)
    $doc = Read-XmlFile -Path $Path
    $node = $doc.SelectSingleNode("/resources/color[@name='$Name']")
    if ($null -eq $node) { return $null }
    return $node.InnerText.Trim()
}

function Test-OverlayBuild {
    param([string]$Name)
    if (-not $aapt2) { return [pscustomobject]@{ Pass = $false; Detail = 'aapt2 not found' } }
    if (-not $androidJar) { return [pscustomobject]@{ Pass = $false; Detail = 'android.jar not found' } }
    $dir = Join-Path $OverlayRoot $Name
    $tmp = Join-Path $TempRoot ("orbo-overlay-check\" + $Name)
    try {
        if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Recurse -Force }
        $null = New-Item -ItemType Directory -Force -Path $tmp
        $zip = Join-Path $tmp 'res.zip'
        $apk = Join-Path $tmp ($Name + '-check.apk')
        $c = Invoke-Capture -FilePath $aapt2 -Arguments @('compile', '--dir', (Join-Path $dir 'res'), '-o', $zip)
        if ($c.ExitCode -ne 0) { return [pscustomobject]@{ Pass = $false; Detail = ('aapt2 compile failed: ' + ($c.Output -join ' | ')) } }
        $l = Invoke-Capture -FilePath $aapt2 -Arguments @(
            'link', '--manifest', (Join-Path $dir 'AndroidManifest.xml'), '-I', $androidJar,
            '--min-sdk-version', '29', '--target-sdk-version', '36',
            '--no-resource-deduping', '--no-resource-removal', '-o', $apk, $zip
        )
        if ($l.ExitCode -ne 0) { return [pscustomobject]@{ Pass = $false; Detail = ('aapt2 link failed: ' + ($l.Output -join ' | ')) } }
        $d = Invoke-Capture -FilePath $aapt2 -Arguments @('dump', 'badging', $apk)
        if ($d.ExitCode -ne 0) { return [pscustomobject]@{ Pass = $false; Detail = ('aapt2 dump badging failed: ' + ($d.Output -join ' | ')) } }
        $overlayLine = (@($d.Output | Where-Object { $_ -match '^overlay:' }) -join ' ')
        return [pscustomobject]@{ Pass = $true; Detail = ('aapt2 compile+link OK; ' + $overlayLine) }
    } catch {
        return [pscustomobject]@{ Pass = $false; Detail = $_.Exception.Message }
    }
}

# --- main ------------------------------------------------------------------
try {
    $variantSuffix = if ($Variant -eq 'debug') { 'Debug' } else { 'Release' }

    # 1. Build (unless -SkipBuild or -CheckOnly).
    if (-not $SkipBuild -and -not $CheckOnly) {
        $gradlew = Join-Path $RepoRoot 'gradlew.bat'
        if (-not (Test-Path -LiteralPath $gradlew)) { throw "Missing Gradle wrapper: $gradlew" }
        $tasks = @()
        foreach ($app in $Apps) { $tasks += ("{0}:assemble{1}" -f $app.Module, $variantSuffix) }
        $gargs = @()
        $gargs += $tasks
        $gargs += '--console=plain'
        if ($Offline) { $gargs += '--offline' }
        Write-Host ("== Building {0} APKs ({1}) ==" -f $Variant, ($tasks -join ' '))
        Push-Location -LiteralPath $RepoRoot
        $old = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        $gradleExit = 1
        try {
            & $gradlew @gargs
            $gradleExit = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $old
            Pop-Location
        }
        if ($gradleExit -ne 0) { throw "Gradle failed with exit code $gradleExit" }
    }

    # 2. Stage APKs into prebuilts/apk/ (unless -CheckOnly).
    if (-not $CheckOnly) {
        $null = New-Item -ItemType Directory -Force -Path $PrebuiltDir
        foreach ($app in $Apps) {
            $src = Get-SourceApkPath -App $app
            if (-not $src) {
                $hint = ''
                if ($SkipBuild) { $hint = ' (remove -SkipBuild to build them)' }
                throw ("Missing APK output for {0} ({1}){2}" -f $app.ModuleName, $Variant, $hint)
            }
            $dest = Join-Path $PrebuiltDir $app.ApkName
            Copy-Item -LiteralPath $src -Destination $dest -Force
            Write-Host ("staged {0} <- {1}" -f $app.ApkName, $src.Substring($RepoRoot.Length + 1))
        }
    }

    # 3. Locate tools.
    $aapt2 = Get-BuildTool -Name 'aapt2.exe'
    $zipalign = $null
    $apksigner = $null
    if ($aapt2) {
        $btDir = Split-Path -Parent $aapt2
        $zCandidate = Join-Path $btDir 'zipalign.exe'
        if (Test-Path -LiteralPath $zCandidate) { $zipalign = $zCandidate }
        $sCandidate = Join-Path $btDir 'apksigner.bat'
        if (Test-Path -LiteralPath $sCandidate) { $apksigner = $sCandidate }
    }
    $sdkForJar = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'E:\dev\android-sdk' }
    $androidJar = Get-AndroidJar -SdkRoot $sdkForJar
    $toolProblems = @()
    if (-not $aapt2) { $toolProblems += 'aapt2.exe missing' }
    if (-not $zipalign) { $toolProblems += 'zipalign.exe missing' }
    if (-not $apksigner) { $toolProblems += 'apksigner.bat missing' }
    if (-not $androidJar) { $toolProblems += 'android.jar missing' }
    Add-Check 'SDK tools (aapt2, zipalign, apksigner, android.jar)' ($toolProblems.Count -eq 0) $(if ($toolProblems.Count -eq 0) { "aapt2=$aapt2; android.jar=$androidJar" } else { $toolProblems -join '; ' })

    # 4. APK presence + privacy/permission policy.
    $missing = @()
    foreach ($app in $Apps) {
        $apk = Join-Path $PrebuiltDir $app.ApkName
        if (-not (Test-Path -LiteralPath $apk)) { $missing += $app.ApkName }
    }
    Add-Check 'Staged APKs present in prebuilts/apk' ($missing.Count -eq 0) $(if ($missing.Count -eq 0) { '8/8 Orbo*.apk' } else { 'missing: ' + ($missing -join ', ') })

    foreach ($app in $Apps) {
        $apk = Join-Path $PrebuiltDir $app.ApkName
        $checkName = "Permissions " + $app.ApkName
        if (-not (Test-Path -LiteralPath $apk)) { Add-Check $checkName $false 'APK missing'; continue }
        if (-not $aapt2) { Add-Check $checkName $false 'aapt2 not found'; continue }
        $r = Invoke-Capture -FilePath $aapt2 -Arguments @('dump', 'permissions', $apk)
        if ($r.ExitCode -ne 0) { Add-Check $checkName $false ("aapt2 exit " + $r.ExitCode + ": " + ($r.Output -join ' | ')); continue }
        $pkg = $null
        $uses = @()
        foreach ($line in $r.Output) {
            if ($line -match '^package:\s+(\S+)') { if (-not $pkg) { $pkg = $Matches[1] } }
            if ($line -match "^uses-permission:\s+name='([^']+)'") { $uses += $Matches[1] }
        }
        $androidPerms = @($uses | Where-Object { $_ -like 'android.permission.*' } | Sort-Object)
        $expected = @($app.AndroidPermissions | Sort-Object)
        $hasInternet = ($androidPerms -contains 'android.permission.INTERNET')
        $expectedInternet = ($expected -contains 'android.permission.INTERNET')
        $pkgOk = ($pkg -eq $app.Package)
        $permsOk = (($androidPerms -join ',') -eq ($expected -join ','))
        $internetOk = ($hasInternet -eq $expectedInternet)
        $pass = $pkgOk -and $permsOk -and $internetOk
        $detail = "pkg=$pkg; INTERNET=$hasInternet (expected $expectedInternet); android.permissions=[$($androidPerms -join ', ')]"
        if (-not $pkgOk) { $detail = "package mismatch (expected $($app.Package)); " + $detail }
        if (-not $permsOk) { $detail = "permission set mismatch (expected [$($expected -join ', ')]); " + $detail }
        Add-Check $checkName $pass $detail
    }

    # 5. APK packaging checks (matching Soong presigned/preprocessed rules).
    $alignFailures = @()
    $sigFailures = @()
    $soFailures = @()
    $dexWarnings = @()
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    foreach ($app in $Apps) {
        $apk = Join-Path $PrebuiltDir $app.ApkName
        if (-not (Test-Path -LiteralPath $apk)) { continue }
        if ($zipalign) {
            $zr = Invoke-Capture -FilePath $zipalign -Arguments @('-c', '-p', '4', $apk)
            if ($zr.ExitCode -ne 0) { $alignFailures += ($app.ApkName + ': ' + ($zr.Output -join ' ')) }
        } else {
            $alignFailures += ($app.ApkName + ': zipalign missing')
        }
        if ($apksigner) {
            $sr = Invoke-Capture -FilePath $apksigner -Arguments @('verify', '--verbose', $apk)
            if ($sr.ExitCode -ne 0) { $sigFailures += ($app.ApkName + ': ' + ($sr.Output -join ' | ')) }
        } else {
            $sigFailures += ($app.ApkName + ': apksigner missing')
        }
        $zip = [System.IO.Compression.ZipFile]::OpenRead($apk)
        try {
            foreach ($entry in $zip.Entries) {
                if ($entry.FullName -match '^lib/.*\.so$' -and ($entry.CompressedLength -ne $entry.Length)) {
                    $soFailures += ($app.ApkName + ':' + $entry.FullName)
                }
                if ($app.Privileged -and $entry.FullName -match '\.dex$' -and ($entry.CompressedLength -ne $entry.Length)) {
                    $dexWarnings += $entry.FullName
                }
            }
        } finally {
            $zip.Dispose()
        }
    }
    Add-Check 'APK alignment (zipalign -c -p 4)' ($alignFailures.Count -eq 0) $(if ($alignFailures.Count -eq 0) { '8/8 aligned' } else { $alignFailures -join '; ' })
    Add-Check 'APK signatures (apksigner verify)' ($sigFailures.Count -eq 0) $(if ($sigFailures.Count -eq 0) { '8/8 verified' } else { $sigFailures -join '; ' })
    Add-Check 'JNI libraries stored uncompressed' ($soFailures.Count -eq 0) $(if ($soFailures.Count -eq 0) { 'all lib/*.so entries are STORED' } else { 'compressed: ' + ($soFailures -join ', ') })
    if ($dexWarnings.Count -gt 0) {
        Add-Warning ("Privileged OrboLauncher has $($dexWarnings.Count) compressed .dex entries. Soong's preprocessed check accepts this unless the product sets PRODUCT_UNCOMPRESS_PRIV_APPS_DEX := true; if that product flag is enabled, rebuild with stored dex or disable the flag before the image build.")
    }

    # 6. Static kit files.
    $requiredFiles = @(
        'Android.bp', 'orbo_gsi.mk', 'README.md', 'pack-apks.ps1', '.gitignore',
        'overlay\OrboThemeOverlay\AndroidManifest.xml',
        'overlay\OrboThemeOverlay\res\values\colors.xml',
        'overlay\OrboThemeOverlay\res\values-night\colors.xml',
        'overlay\OrboThemeOverlay\res\values\dimens.xml',
        'overlay\OrboSystemUiOverlay\AndroidManifest.xml',
        'overlay\OrboSystemUiOverlay\res\values\colors.xml',
        'overlay\OrboSystemUiOverlay\res\values-night\colors.xml',
        'overlay\OrboSystemUiOverlay\res\values\dimens.xml',
        'local_manifests\orbo_treble.xml',
        'prebuilts\apk\.gitkeep'
    )
    $missingFiles = @($requiredFiles | Where-Object { -not (Test-Path -LiteralPath (Join-Path $KitRoot $_)) })
    Add-Check 'Kit files present' ($missingFiles.Count -eq 0) $(if ($missingFiles.Count -eq 0) { "$($requiredFiles.Count)/$($requiredFiles.Count) files" } else { 'missing: ' + ($missingFiles -join ', ') })

    Test-OverlayManifest -Label 'framework (android)' -RelativePath 'overlay\OrboThemeOverlay\AndroidManifest.xml' -ExpectedPackage 'org.orbo.overlay.theme' -ExpectedTarget 'android'
    Test-OverlayManifest -Label 'SystemUI (com.android.systemui)' -RelativePath 'overlay\OrboSystemUiOverlay\AndroidManifest.xml' -ExpectedPackage 'org.orbo.overlay.systemui' -ExpectedTarget 'com.android.systemui'

    try {
        $lightPath = Join-Path $KitRoot 'overlay\OrboThemeOverlay\res\values\colors.xml'
        $nightPath = Join-Path $KitRoot 'overlay\OrboThemeOverlay\res\values-night\colors.xml'
        $tokenChecks = @(
            @($lightPath, 'system_background_light', '#F5F3EE'),
            @($lightPath, 'system_surface_light', '#F5F3EE'),
            @($lightPath, 'system_on_background_light', '#000000'),
            @($lightPath, 'system_primary_light', '#FF6B57'),
            @($lightPath, 'accent_device_default_light', '#FF6B57'),
            @($nightPath, 'system_background_dark', '#000000'),
            @($nightPath, 'system_surface_dark', '#000000'),
            @($nightPath, 'system_on_background_dark', '#F5F3EE'),
            @($nightPath, 'system_primary_dark', '#FF6B57'),
            @($nightPath, 'accent_device_default_dark', '#FF6B57')
        )
        $badTokens = @()
        foreach ($tc in $tokenChecks) {
            $actual = Get-XmlColor -Path $tc[0] -Name $tc[1]
            if ($actual -ne $tc[2]) { $badTokens += ("{0}={1} (expected {2})" -f $tc[1], $actual, $tc[2]) }
        }
        Add-Check 'Overlay colour tokens (light + night)' ($badTokens.Count -eq 0) $(if ($badTokens.Count -eq 0) { '#F5F3EE background/surface, #000000 dark background, #FF6B57 accent mapped' } else { $badTokens -join '; ' })

        $uiLightOk = ((Get-XmlColor -Path (Join-Path $KitRoot 'overlay\OrboSystemUiOverlay\res\values\colors.xml') -Name 'system_bar_background_opaque') -eq '#F5F3EE')
        $uiNightOk = ((Get-XmlColor -Path (Join-Path $KitRoot 'overlay\OrboSystemUiOverlay\res\values-night\colors.xml') -Name 'system_bar_background_opaque') -eq '#000000')
        Add-Check 'SystemUI overlay shell colour tokens' ($uiLightOk -and $uiNightOk) ("system_bar_background_opaque light=#F5F3EE, night=#000000")

        $flatProblems = @()
        foreach ($rel in @(
            'overlay\OrboThemeOverlay\res\values\colors.xml',
            'overlay\OrboThemeOverlay\res\values-night\colors.xml',
            'overlay\OrboSystemUiOverlay\res\values\colors.xml',
            'overlay\OrboSystemUiOverlay\res\values-night\colors.xml'
        )) {
            $doc = Read-XmlFile -Path (Join-Path $KitRoot $rel)
            foreach ($node in @($doc.SelectNodes('/resources/color'))) {
                $val = $node.InnerText.Trim()
                if ($val -notmatch '^#[0-9A-F]{6}$') { $flatProblems += ("{0}: {1}={2}" -f $rel, $node.GetAttribute('name'), $val) }
            }
        }
        Add-Check 'Overlay colours are flat 6-digit hex tokens' ($flatProblems.Count -eq 0) $(if ($flatProblems.Count -eq 0) { 'no gradients/alpha/refs' } else { $flatProblems -join '; ' })

        $dimenProblems = @()
        $dimenCount = 0
        $dimenNames = @()
        foreach ($rel in @(
            'overlay\OrboThemeOverlay\res\values\dimens.xml',
            'overlay\OrboSystemUiOverlay\res\values\dimens.xml'
        )) {
            $doc = Read-XmlFile -Path (Join-Path $KitRoot $rel)
            foreach ($node in @($doc.SelectNodes('/resources/dimen'))) {
                $dimenCount++
                $n = $node.GetAttribute('name')
                $dimenNames += $n
                $val = $node.InnerText.Trim()
                if ($val -ne '8dp') { $dimenProblems += ("{0}={1}" -f $n, $val) }
            }
        }
        foreach ($reqDimen in @('dialog_corner_radius', 'qs_corner_radius', 'notification_corner_radius', 'bottom_sheet_corner_radius')) {
            if ($dimenNames -notcontains $reqDimen) { $dimenProblems += ("missing " + $reqDimen) }
        }
        Add-Check 'Orbo radius tokens are 8dp' ($dimenProblems.Count -eq 0) $(if ($dimenProblems.Count -eq 0) { "$dimenCount dimens = 8dp (framework + SystemUI)" } else { $dimenProblems -join '; ' })
    } catch {
        Add-Check 'Overlay resource files parse' $false $_.Exception.Message
    }

    $overlayFramework = Test-OverlayBuild -Name 'OrboThemeOverlay'
    Add-Check 'aapt2 compile+link: OrboThemeOverlay' $overlayFramework.Pass $overlayFramework.Detail
    $overlaySystemUi = Test-OverlayBuild -Name 'OrboSystemUiOverlay'
    Add-Check 'aapt2 compile+link: OrboSystemUiOverlay' $overlaySystemUi.Pass $overlaySystemUi.Detail

    # 7. Android.bp structure.
    try {
        $bpPath = Join-Path $KitRoot 'Android.bp'
        $blocks = @(Get-BpBlocks -Path $bpPath)
        $imports = @($blocks | Where-Object { $_.Type -eq 'android_app_import' })
        $rros = @($blocks | Where-Object { $_.Type -eq 'runtime_resource_overlay' })
        $byName = @{}
        foreach ($b in $blocks) {
            if ($b.Text -match 'name:\s*"([^"]+)"') { $byName[$Matches[1]] = $b }
        }
        $problems = @()
        if ($imports.Count -ne 8) { $problems += "expected 8 android_app_import blocks, found $($imports.Count)" }
        foreach ($app in $Apps) {
            $name = $app.ModuleName
            if (-not $byName.ContainsKey($name)) { $problems += "$name missing"; continue }
            $b = $byName[$name]
            if ($b.Type -ne 'android_app_import') { $problems += "$name wrong module type $($b.Type)"; continue }
            $t = $b.Text
            if ($t -notmatch ('apk:\s*"prebuilts/apk/' + [regex]::Escape($app.ApkName) + '"')) { $problems += "$name apk path" }
            if ($t -notmatch 'presigned:\s*true') { $problems += "$name presigned" }
            if ($t -notmatch 'preprocessed:\s*true') { $problems += "$name preprocessed" }
            if ($t -notmatch '(?s)dex_preopt:\s*\{\s*enabled:\s*false,?\s*\}') { $problems += "$name dex_preopt disabled" }
            if ($t -match 'certificate\s*:') { $problems += "$name must not set certificate with presigned" }
        }
        Add-Check 'Android.bp: 8 presigned/preprocessed app imports' ($problems.Count -eq 0) $(if ($problems.Count -eq 0) { 'presigned, preprocessed, dex_preopt disabled, no certificate overrides' } else { $problems -join '; ' })

        $problems = @()
        if ($byName.ContainsKey('OrboLauncher')) {
            $lt = $byName['OrboLauncher'].Text
            if ($lt -notmatch 'privileged:\s*true') { $problems += 'launcher not privileged' }
            if ($lt -notmatch '(?s)overrides:\s*\[\s*"Launcher3",\s*"Launcher3QuickStep",\s*"Trebuchet"\s*\]') { $problems += 'launcher overrides mismatch' }
        } else { $problems += 'OrboLauncher missing' }
        if ($byName.ContainsKey('OrboGallery')) {
            if ($byName['OrboGallery'].Text -notmatch '(?s)overrides:\s*\[\s*"Gallery2",\s*"Glimpse"\s*\]') { $problems += 'gallery overrides mismatch' }
        } else { $problems += 'OrboGallery missing' }
        foreach ($n in @('OrboNotes', 'OrboFiles', 'OrboDialer', 'OrboMessages', 'OrboStore', 'OrboLink')) {
            if (-not $byName.ContainsKey($n)) { $problems += "$n missing"; continue }
            if ($byName[$n].Text -match 'overrides\s*:') { $problems += "$n must not override" }
            if ($byName[$n].Text -match 'privileged\s*:\s*true') { $problems += "$n must not be privileged" }
        }
        $allBp = [System.IO.File]::ReadAllText($bpPath, [System.Text.Encoding]::UTF8)
        if ($allBp -match '(?s)overrides\s*:\s*\[[^\]]*"(Dialer|Messaging|DocumentsUI)"') { $problems += 'forbidden override (Dialer/Messaging/DocumentsUI)' }
        Add-Check 'Android.bp: overrides (launcher privileged; gallery; no Dialer/Messaging/DocumentsUI)' ($problems.Count -eq 0) $(if ($problems.Count -eq 0) { 'Launcher -> Launcher3, Launcher3QuickStep, Trebuchet; Gallery -> Gallery2, Glimpse; Dialer/Messages/Files not replaced' } else { $problems -join '; ' })

        $problems = @()
        if ($rros.Count -ne 2) { $problems += "expected 2 runtime_resource_overlay blocks, found $($rros.Count)" }
        foreach ($pair in @(@('OrboThemeOverlay', 'OrboThemeOverlay'), @('OrboSystemUiOverlay', 'OrboSystemUiOverlay'))) {
            $n = $pair[0]
            $dir = $pair[1]
            if (-not $byName.ContainsKey($n)) { $problems += "$n missing"; continue }
            $b = $byName[$n]
            if ($b.Type -ne 'runtime_resource_overlay') { $problems += "$n wrong module type"; continue }
            if ($b.Text -notmatch ('manifest:\s*"overlay/' + $dir + '/AndroidManifest\.xml"')) { $problems += "$n manifest path" }
            if ($b.Text -notmatch ('(?s)resource_dirs:\s*\[\s*"overlay/' + $dir + '/res"\s*\]')) { $problems += "$n resource_dirs" }
            if ($b.Text -notmatch 'product_specific:\s*true') { $problems += "$n not product_specific" }
        }
        Add-Check 'Android.bp: two product RRO modules' ($problems.Count -eq 0) $(if ($problems.Count -eq 0) { 'OrboThemeOverlay + OrboSystemUiOverlay, product_specific' } else { $problems -join '; ' })
    } catch {
        Add-Check 'Android.bp parse' $false $_.Exception.Message
    }

    # 8. orbo_gsi.mk.
    try {
        $mk = Get-MakeText -Path (Join-Path $KitRoot 'orbo_gsi.mk')
        $pkgLists = @()
        foreach ($m in [regex]::Matches($mk, 'PRODUCT_PACKAGES\s*\+=\s*([^\n]+)')) {
            $pkgLists += @($m.Groups[1].Value -split '\s+' | Where-Object { $_ })
        }
        $expectedModules = @('OrboLauncher', 'OrboNotes', 'OrboFiles', 'OrboGallery', 'OrboDialer', 'OrboMessages', 'OrboStore', 'OrboLink', 'OrboThemeOverlay', 'OrboSystemUiOverlay')
        $missingModules = @($expectedModules | Where-Object { $pkgLists -notcontains $_ })
        Add-Check 'orbo_gsi.mk: PRODUCT_PACKAGES lists 8 apps + 2 overlays' ($missingModules.Count -eq 0) $(if ($missingModules.Count -eq 0) { 'all 10 modules present' } else { 'missing: ' + ($missingModules -join ', ') })

        $propOk = ($mk -match 'PRODUCT_PROPERTY_OVERRIDES\s*\+=') -and
                  ($mk -match 'ro\.orbo\.os\.variant=\$\(ORBO_OS_VARIANT\)') -and
                  ($mk -match 'ro\.orbo\.version=\$\(ORBO_VERSION\)') -and
                  ($mk -match 'ORBO_OS_VARIANT\s*\?=\s*gsi') -and
                  ($mk -match 'ORBO_VERSION\s*\?=\s*1\.0')
        Add-Check 'orbo_gsi.mk: ro.orbo.os.variant + ro.orbo.version' $propOk 'defaults gsi / 1.0 via ORBO_OS_VARIANT and ORBO_VERSION'

        $activeAllow = ($mk -match '(?m)^\s*PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST\s*[:+]?=')
        Add-Check 'orbo_gsi.mk: no active redundant allowed-list entries' (-not $activeAllow) $(if (-not $activeAllow) { 'relying on gsi_release.mk system/product/%' } else { 'active PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST entry found' })
    } catch {
        Add-Check 'orbo_gsi.mk parse' $false $_.Exception.Message
    }

    # 9. Local manifest.
    try {
        $doc = Read-XmlFile -Path (Join-Path $KitRoot 'local_manifests\orbo_treble.xml')
        $projects = @($doc.SelectNodes('/manifest/project'))
        $orboProjects = @($projects | Where-Object { $_.GetAttribute('path') -eq 'vendor/orbo' })
        $removes = @($doc.SelectNodes('/manifest/remove-project') | ForEach-Object { $_.GetAttribute('name') } | Sort-Object)
        $expectedRemoves = @(
            'LineageOS/android_packages_apps_Gallery2',
            'LineageOS/android_packages_apps_Trebuchet',
            'platform/packages/apps/Browser2',
            'platform/packages/apps/Music'
        ) | Sort-Object
        $ok = ($orboProjects.Count -eq 1) -and (($removes -join '|') -eq ($expectedRemoves -join '|'))
        $detail = "projects=$($projects.Count) (vendor/orbo=$($orboProjects.Count)); remove-project=$($removes -join ', ')"
        Add-Check 'local_manifests/orbo_treble.xml: vendor/orbo + only 4 safe remove-project entries' $ok $detail
    } catch {
        Add-Check 'local_manifests/orbo_treble.xml parse' $false $_.Exception.Message
    }
} catch {
    Write-Host ("[FAIL] fatal: " + $_.Exception.Message) -ForegroundColor Red
    exit 1
}

# --- summary ---------------------------------------------------------------
Write-Host ''
foreach ($w in $script:Warnings) {
    Write-Host ("[WARN] " + $w) -ForegroundColor Yellow
}
$passed = @($script:Checks | Where-Object { $_.Pass })
$failed = @($script:Checks | Where-Object { -not $_.Pass })
Write-Host ("Summary: {0}/{1} checks passed, {2} failed, {3} warnings." -f $passed.Count, $script:Checks.Count, $failed.Count, $script:Warnings.Count)
if ($failed.Count -gt 0) {
    Write-Host 'FAILED checks:'
    foreach ($f in $failed) { Write-Host ("  - {0}: {1}" -f $f.Name, $f.Detail) }
    exit 1
}
exit 0
