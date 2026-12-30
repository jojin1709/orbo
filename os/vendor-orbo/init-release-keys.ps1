#requires -Version 5.1
<#
.SYNOPSIS
    Create the offline Orbo release signing keys outside the git repository.

.DESCRIPTION
    Creates, under E:\dev\orbo-keys\ (never inside E:\orbo or E:\dev\orbo-os):
      * orbo-release.p12      PKCS12 keystore for Android APK signing
                              (alias orbo-release, RSA 4096, 10000 days)
      * orbo-os-private.pem   ECDSA P-256 PKCS#8 private key for CatalogTool
                              manifest signing (keep offline, never commit)
      * orbo-os-public.pem    ECDSA P-256 SPKI public key for orbo-installer
    and copies ONLY the public key to os/vendor-orbo/keys/orbo-os-public.pem.

    The PKCS12 password is read from ORBO_KEYSTORE_PASS, or prompted for
    securely when the variable is unset. It is never written to disk, printed,
    or passed on a command line (keytool reads it via -storepass:env).

    Existing local key files are never overwritten unless -Force is passed.

.PARAMETER Force
    Rotate the local signing identity by overwriting existing key files.
    This breaks signature continuity for updates signed with the old keys.
#>
[CmdletBinding()]
param(
    [switch]$Force
)

Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'

$KeyDir = 'E:\dev\orbo-keys'
$KeyAlias = 'orbo-release'
$ValidityDays = 10000
$KeyStorePath = Join-Path $KeyDir 'orbo-release.p12'
$PrivateKeyPath = Join-Path $KeyDir 'orbo-os-private.pem'
$PublicKeyPath = Join-Path $KeyDir 'orbo-os-public.pem'

$KitRoot = $PSScriptRoot
$RepoRoot = (Resolve-Path -LiteralPath (Join-Path $KitRoot '..\..')).Path
$CatalogTool = Join-Path $RepoRoot 'tools\catalog\CatalogTool.java'
$RepoPublicDir = Join-Path $KitRoot 'keys'
$RepoPublicPath = Join-Path $RepoPublicDir 'orbo-os-public.pem'

$stageDir = $null
$tempPassSet = $false
$hasPrevPass = Test-Path Env:ORBO_KEYSTORE_PASS
$prevPass = if ($hasPrevPass) { $env:ORBO_KEYSTORE_PASS } else { $null }

function Find-JavaTool {
    param([string]$Name)
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if ($env:JAVA_HOME) {
        foreach ($suffix in @('.exe', '')) {
            $candidate = Join-Path $env:JAVA_HOME ('bin\' + $Name + $suffix)
            if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
        }
    }
    throw "$Name was not found. Install a JDK 17+ and put java/keytool on PATH (or set JAVA_HOME)."
}

function Invoke-Captured {
    param(
        [string]$FilePath,
        [string[]]$Arguments,
        [string]$What
    )
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $raw = @(& $FilePath @Arguments 2>&1)
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $old
    }
    if ($code -ne 0) {
        $text = (@($raw | ForEach-Object { "$_" }) -join "`n").Trim()
        throw ("{0} failed with exit code {1}: {2}" -f $What, $code, $text)
    }
    return $raw
}

function Read-KeyStorePassword {
    $fromEnv = $env:ORBO_KEYSTORE_PASS
    if ($null -ne $fromEnv -and $fromEnv.Length -gt 0) {
        if ($fromEnv.Length -lt 6) {
            throw 'ORBO_KEYSTORE_PASS must be at least 6 characters (PKCS12/keytool minimum).'
        }
        return [pscustomobject]@{ Password = $fromEnv; FromEnv = $true }
    }
    if ([Console]::IsInputRedirected) {
        throw 'ORBO_KEYSTORE_PASS is not set and the console is not interactive. Set ORBO_KEYSTORE_PASS and re-run.'
    }
    $first = Read-Host -AsSecureString -Prompt "Choose a PKCS12 password for $KeyStorePath (min 6 chars)"
    $second = Read-Host -AsSecureString -Prompt 'Confirm PKCS12 password'
    $p1 = (New-Object System.Net.NetworkCredential('', $first)).Password
    $p2 = (New-Object System.Net.NetworkCredential('', $second)).Password
    if ($p1.Length -lt 6) {
        throw 'Password must be at least 6 characters (PKCS12/keytool minimum).'
    }
    if ($p1 -cne $p2) {
        throw 'Passwords do not match.'
    }
    return [pscustomobject]@{ Password = $p1; FromEnv = $false }
}

function Get-PublicKeyFingerprint {
    param([string]$PemPath)
    $text = [System.IO.File]::ReadAllText($PemPath)
    $match = [regex]::Match($text, '(?s)-----BEGIN PUBLIC KEY-----\s*(.*?)\s*-----END PUBLIC KEY-----')
    if (-not $match.Success) {
        throw "Public key file is not an X.509 SubjectPublicKeyInfo PEM: $PemPath"
    }
    $body = ($match.Groups[1].Value -replace '\s+', '')
    $der = [Convert]::FromBase64String($body)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha.ComputeHash($der)
    } finally {
        $sha.Dispose()
    }
    return (($hash | ForEach-Object { $_.ToString('X2') }) -join ':')
}

try {
    # Keep all private key material outside the git repositories.
    $resolvedKeyDir = [System.IO.Path]::GetFullPath($KeyDir).TrimEnd('\')
    foreach ($forbidden in @($RepoRoot, 'E:\dev\orbo-os')) {
        $prefix = [System.IO.Path]::GetFullPath($forbidden).TrimEnd('\')
        if ($resolvedKeyDir.Equals($prefix, [System.StringComparison]::OrdinalIgnoreCase) -or
            $resolvedKeyDir.StartsWith($prefix + '\', [System.StringComparison]::OrdinalIgnoreCase)) {
            throw "Refusing to store keys inside $prefix (key directory must be $KeyDir)."
        }
    }
    if (-not $resolvedKeyDir.Equals('E:\dev\orbo-keys', [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Unexpected key directory: $resolvedKeyDir"
    }

    # The kit is part of the main repo checkout that also holds CatalogTool.java.
    if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot 'settings.gradle.kts') -PathType Leaf)) {
        throw "Repo root not found from $KitRoot (expected settings.gradle.kts under $RepoRoot)."
    }
    if (-not (Test-Path -LiteralPath $CatalogTool -PathType Leaf)) {
        throw "CatalogTool.java not found: $CatalogTool"
    }

    # Load the project environment helper if present (keeps temp/caches on E:).
    $envScript = 'E:\dev\set-orbo-env.ps1'
    if (Test-Path -LiteralPath $envScript) {
        . $envScript
    }

    $java = Find-JavaTool -Name 'java'
    $keytool = Find-JavaTool -Name 'keytool'

    if (Test-Path -LiteralPath $KeyDir) {
        if (-not (Test-Path -LiteralPath $KeyDir -PathType Container)) {
            throw "Key path exists but is not a directory: $KeyDir"
        }
    }

    $existing = @()
    foreach ($p in @($KeyStorePath, $PrivateKeyPath, $PublicKeyPath)) {
        if (Test-Path -LiteralPath $p) { $existing += $p }
    }
    if ($existing.Count -gt 0 -and -not $Force) {
        throw ("Refusing to overwrite existing key files: {0}. Re-run with -Force only if you intend to rotate the signing identity." -f ($existing -join ', '))
    }

    $cred = Read-KeyStorePassword
    if (-not $cred.FromEnv) {
        $env:ORBO_KEYSTORE_PASS = $cred.Password
        $tempPassSet = $true
    }

    if (-not (Test-Path -LiteralPath $KeyDir)) {
        $null = New-Item -ItemType Directory -Path $KeyDir -Force
    }
    $stageDir = Join-Path $KeyDir ('.init-' + [Guid]::NewGuid().ToString('N'))
    $null = New-Item -ItemType Directory -Path $stageDir -Force
    $stageKeystore = Join-Path $stageDir 'orbo-release.p12'
    $stagePrivate = Join-Path $stageDir 'orbo-os-private.pem'
    $stagePublic = Join-Path $stageDir 'orbo-os-public.pem'

    Write-Host "Generating RSA 4096 PKCS12 keystore ($KeyAlias, $ValidityDays days) with keytool..."
    $keytoolArgs = @(
        '-genkeypair',
        '-alias', $KeyAlias,
        '-keyalg', 'RSA',
        '-keysize', '4096',
        '-sigalg', 'SHA256withRSA',
        '-validity', [string]$ValidityDays,
        '-dname', 'CN=Orbo Release, OU=Orbo OS, O=Orbo, C=US',
        '-keystore', $stageKeystore,
        '-storetype', 'PKCS12',
        '-storepass:env', 'ORBO_KEYSTORE_PASS'
    )
    $null = Invoke-Captured -FilePath $keytool -Arguments $keytoolArgs -What 'keytool -genkeypair'

    Write-Host 'Generating ECDSA P-256 manifest signing keypair with CatalogTool (Java KeyPairGenerator)...'
    $null = Invoke-Captured -FilePath $java -Arguments @($CatalogTool, 'genkey', $stagePrivate, $stagePublic) -What 'CatalogTool genkey'

    foreach ($p in @($stageKeystore, $stagePrivate, $stagePublic)) {
        if (-not (Test-Path -LiteralPath $p -PathType Leaf)) {
            throw "Expected key output was not created: $p"
        }
        if ((Get-Item -LiteralPath $p).Length -le 0) {
            throw "Key output is empty: $p"
        }
    }
    $privText = [System.IO.File]::ReadAllText($stagePrivate)
    if ($privText -notmatch '-----BEGIN PRIVATE KEY-----') {
        throw "Generated private key is not PKCS#8 PEM: $stagePrivate"
    }
    $fingerprint = Get-PublicKeyFingerprint -PemPath $stagePublic

    # All outputs verified: publish them atomically enough (same volume copy).
    Copy-Item -LiteralPath $stageKeystore -Destination $KeyStorePath -Force
    Copy-Item -LiteralPath $stagePrivate -Destination $PrivateKeyPath -Force
    Copy-Item -LiteralPath $stagePublic -Destination $PublicKeyPath -Force

    if (-not (Test-Path -LiteralPath $RepoPublicDir)) {
        $null = New-Item -ItemType Directory -Path $RepoPublicDir -Force
    }
    $publicUnchanged = $false
    if (Test-Path -LiteralPath $RepoPublicPath -PathType Leaf) {
        $oldPub = [System.IO.File]::ReadAllText($RepoPublicPath).Trim()
        $newPub = [System.IO.File]::ReadAllText($stagePublic).Trim()
        $publicUnchanged = ($oldPub -ceq $newPub)
    }
    Copy-Item -LiteralPath $stagePublic -Destination $RepoPublicPath -Force

    Write-Host ''
    Write-Host 'Offline Orbo release signing keys are ready.'
    Write-Host ("  PKCS12 keystore (APK signing):       {0}" -f $KeyStorePath)
    Write-Host ("    alias {0}, RSA 4096, SHA256withRSA, validity {1} days" -f $KeyAlias, $ValidityDays)
    Write-Host ("  ECDSA P-256 private key (offline):   {0}" -f $PrivateKeyPath)
    Write-Host ("  ECDSA P-256 public key:              {0}" -f $PublicKeyPath)
    Write-Host ("  Public key copied into repo:         {0}" -f $RepoPublicPath)
    if ($publicUnchanged) {
        Write-Host '  (repo public key was already identical)'
    } else {
        Write-Host '  (repo public key changed; review and commit it)'
    }
    Write-Host ("  Public key SHA-256 fingerprint (SPKI DER): {0}" -f $fingerprint)
    Write-Host ''
    Write-Host 'The private key files stay in E:\dev\orbo-keys and must never be committed or copied into a repo.'
    Write-Host 'Next steps (supply your own password; this script never stores or prints it):'
    Write-Host ("  `$env:ORBO_KEYSTORE_PATH = '{0}'" -f $KeyStorePath)
    Write-Host "  `$env:ORBO_KEYSTORE_PASS = '<your PKCS12 password>'"
    Write-Host ("  powershell -NoProfile -ExecutionPolicy Bypass -File `"{0}`" -Variant release -Offline" -f (Join-Path $KitRoot 'pack-apks.ps1'))
} catch {
    Write-Host ("[FAIL] " + $_.Exception.Message) -ForegroundColor Red
    exit 1
} finally {
    if ($tempPassSet) {
        if ($hasPrevPass) {
            $env:ORBO_KEYSTORE_PASS = $prevPass
        } else {
            Remove-Item Env:ORBO_KEYSTORE_PASS -ErrorAction SilentlyContinue
        }
    }
    if ($null -ne $stageDir -and (Test-Path -LiteralPath $stageDir)) {
        Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
