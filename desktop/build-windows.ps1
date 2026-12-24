# Builds Sonin for Windows from this repo, in the E: mirror (Gradle 9 refuses to build on the NAS), and puts the program in
# desktop\dist\Sonin.exe in the mirror, with its SHA-256, plus the same program as PairFree.exe so a copy from
# before the rename still finds its update. With -Key (the private release key, outside the repo) it also writes
# the .sig beside each; upload all four to the release (docs/DESKTOP.md, section 7).
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File desktop\build-windows.ps1 [-Key E:\Builds\releases\pairfree-update.pem]
# With -Key, Sonin.exe, PairFree.exe and sonin-v<version>-setup.exe each get a .sig; upload all of them.
#
# For a release build from a fresh clone of the tag, run this from that clone's folder (the mirror step is skipped when -Mirror is off).
param(
    [string]$Key = "",
    [switch]$NoMirror
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
if (-not $NoMirror) {
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $repo ".vscode\mirror-build.ps1")
    if ($LASTEXITCODE -ne 0) { throw "the mirror step failed" }
    $build = "E:\Builds\PairFree"
} else {
    $build = $repo
}
$version = (Select-String -Path (Join-Path $repo "android\app\build.gradle.kts") -Pattern 'versionName = "([\d.]+)"').Matches[0].Groups[1].Value
Push-Location (Join-Path $build "android")
try {
    & .\gradlew.bat -p ..\desktop :app:linkReleaseExecutableMingwX64 --console=plain
    if ($LASTEXITCODE -ne 0) { throw "the build failed" }
} finally {
    Pop-Location
}
$dist = Join-Path $build "desktop\dist"
New-Item -ItemType Directory -Force $dist | Out-Null
$exe = Join-Path $dist "Sonin.exe"
Copy-Item (Join-Path $build "desktop\app\build\bin\mingwX64\releaseExecutable\Sonin.exe") $exe -Force
Copy-Item $exe (Join-Path $dist "PairFree.exe") -Force
if ($Key -ne "") {
    & python (Join-Path $repo "tools\release_signing.py") sign $exe --private $Key
    if ($LASTEXITCODE -ne 0) { throw "signing failed" }
    Copy-Item "$exe.sig" (Join-Path $dist "PairFree.exe.sig") -Force
}
$hash = (Get-FileHash $exe -Algorithm SHA256).Hash.ToLower()
"{0}  {1}  ({2:N1} MB)" -f $hash, $exe, ((Get-Item $exe).Length / 1MB)
# The installer (desktop/installer/pairfree.iss, Inno Setup): built when ISCC is there, skipped with a warning when it is not.
$isccCmd = Get-Command ISCC.exe -ErrorAction SilentlyContinue
$iscc = if ($isccCmd) { $isccCmd.Source } else { $null }
if (-not $iscc) {
    $candidate = Join-Path ${env:ProgramFiles(x86)} "Inno Setup 6\ISCC.exe"
    if (Test-Path $candidate) { $iscc = $candidate }
}
if ($iscc) {
    & $iscc "/DMyAppVersion=$version" (Join-Path $build "desktop\installer\pairfree.iss")
    if ($LASTEXITCODE -ne 0) { throw "the installer build failed" }
    $setup = Join-Path $dist "sonin-v$version-setup.exe"
    $setupHash = (Get-FileHash $setup -Algorithm SHA256).Hash.ToLower()
    "{0}  {1}  ({2:N1} MB)" -f $setupHash, $setup, ((Get-Item $setup).Length / 1MB)
    if ($Key -ne "") {
        & python (Join-Path $repo "tools\release_signing.py") sign $setup --private $Key
        if ($LASTEXITCODE -ne 0) { throw "installer signing failed" }
        Write-Host "signed installer: $setup.sig"
    }
} else {
    Write-Warning "Inno Setup (ISCC.exe) not found: the installer was not built; the exe is in $dist"
}
