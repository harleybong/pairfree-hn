# Packs the unsigned Microsoft Store MSIX for Sonin with MakeAppx.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File desktop\store\build-msix.ps1 [-Exe desktop\dist\Sonin.exe]
#
# The version comes from android/app/build.gradle.kts (3.2.0 becomes 3.2.0.0),
# the identity is the exact one Partner Center reserved (see AppxManifest.xml),
# and the logos are generated from the repository icon, so no binary asset has
# to live in the repository. The package is deliberately unsigned: Partner
# Center signs the accepted package. Do not sign it with a local certificate
# for Store submission. For the same reason the Windows App Certification Kit
# cannot validate this file on a build runner, because WACK installs the
# package and Windows refuses an unsigned one; certification runs WACK on the
# signed package after submission.
param(
    [string]$Exe = "",
    [string]$Output = ""
)
$ErrorActionPreference = "Stop"

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\.."))
if ($Exe -eq "") { $Exe = Join-Path $repo "desktop\dist\Sonin.exe" }
if (-not (Test-Path $Exe)) { throw "Sonin.exe not found: $Exe" }

$gradle = Get-Content (Join-Path $repo "android\app\build.gradle.kts") -Raw
if ($gradle -notmatch 'versionName = "(\d+\.\d+\.\d+)"') { throw "versionName not found in android/app/build.gradle.kts" }
$version = $Matches[1] + ".0"
if ($Output -eq "") { $Output = Join-Path $repo "desktop\dist\Sonin-$version-x64.msix" }

$makeAppx = Get-Command MakeAppx.exe -ErrorAction SilentlyContinue
if ($makeAppx) {
    $makeAppxPath = $makeAppx.Source
} else {
    $candidate = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\MakeAppx.exe" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if (-not $candidate) { throw "MakeAppx.exe not found. Install the Windows SDK packaging tools." }
    $makeAppxPath = $candidate.FullName
}

$stage = Join-Path ([IO.Path]::GetTempPath()) ("sonin-msix-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force (Join-Path $stage "Assets") | Out-Null
try {
    Copy-Item $Exe (Join-Path $stage "Sonin.exe")

    # Logos from the 512x512 repository icon, at every size the manifest names.
    Add-Type -AssemblyName System.Drawing
    $iconPath = Join-Path $repo "fastlane\metadata\android\en-US\images\icon.png"
    $icon = [System.Drawing.Image]::FromFile($iconPath)
    try {
        function Save-Logo([int]$Width, [int]$Height, [string]$Name) {
            $bitmap = New-Object System.Drawing.Bitmap($Width, $Height)
            try {
                $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
                try {
                    $graphics.Clear([System.Drawing.Color]::Transparent)
                    $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                    $side = [Math]::Min($Width, $Height)
                    $x = [int](($Width - $side) / 2)
                    $y = [int](($Height - $side) / 2)
                    $graphics.DrawImage($icon, $x, $y, $side, $side)
                } finally { $graphics.Dispose() }
                $bitmap.Save((Join-Path $stage "Assets\$Name"), [System.Drawing.Imaging.ImageFormat]::Png)
            } finally { $bitmap.Dispose() }
        }
        Save-Logo 50 50 "StoreLogo.png"
        Save-Logo 100 100 "StoreLogo.scale-200.png"
        Save-Logo 44 44 "Square44x44Logo.png"
        Save-Logo 88 88 "Square44x44Logo.scale-200.png"
        Save-Logo 71 71 "Square71x71Logo.png"
        Save-Logo 150 150 "Square150x150Logo.png"
        Save-Logo 300 300 "Square150x150Logo.scale-200.png"
        Save-Logo 310 310 "Square310x310Logo.png"
        Save-Logo 310 150 "Wide310x150Logo.png"
    } finally { $icon.Dispose() }

    $manifest = Get-Content (Join-Path $PSScriptRoot "AppxManifest.xml") -Raw
    foreach ($exact in @('Name="HarleyBong.Sonin"', 'Publisher="CN=F5A3D2FC-5764-4FCB-A507-BCA4C1215B5A"', "<PublisherDisplayName>HarleyBong</PublisherDisplayName>")) {
        if (-not $manifest.Contains($exact)) { throw "AppxManifest.xml lost its reserved Store identity: $exact" }
    }
    # Rewrite only the Identity version. A bare Version="..." pattern also
    # matches inside MinVersion="10.0.19041.0" and once turned the Windows
    # floor into the app version, which Partner Center refused.
    $identityVersion = [regex]::new('(?s)(<Identity\b[^>]*?\bVersion=")\d+\.\d+\.\d+\.\d+(")')
    if ($identityVersion.Matches($manifest).Count -ne 1) { throw "AppxManifest.xml must have exactly one Identity Version" }
    $minVersion = [regex]::Match($manifest, '\bMinVersion="([^"]+)"')
    if (-not $minVersion.Success) { throw "AppxManifest.xml lost its TargetDeviceFamily MinVersion" }
    $manifest = $identityVersion.Replace($manifest, "`${1}$version`${2}", 1)
    if (-not $manifest.Contains("MinVersion=`"$($minVersion.Groups[1].Value)`"")) {
        throw "rewriting the Identity version changed MinVersion"
    }
    Set-Content -Path (Join-Path $stage "AppxManifest.xml") -Value $manifest -Encoding UTF8

    $outputPath = [IO.Path]::GetFullPath($Output)
    New-Item -ItemType Directory -Force (Split-Path $outputPath) | Out-Null
    if (Test-Path $outputPath) { Remove-Item $outputPath }
    & $makeAppxPath pack /d $stage /p $outputPath /o
    if ($LASTEXITCODE -ne 0) { throw "MakeAppx failed with exit code $LASTEXITCODE" }
    Write-Host "Unsigned Store package ready for Partner Center: $outputPath"
} finally {
    Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue
}
