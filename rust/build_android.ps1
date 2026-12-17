$ErrorActionPreference = "Stop"
$cargoBin = Join-Path $env:USERPROFILE ".cargo\bin"
if (Test-Path $cargoBin) { $env:PATH = "$cargoBin;" + $env:PATH }

$rustDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$rootDir = Split-Path -Parent $rustDir
$jniLibs = Join-Path $rootDir "app\src\main\jniLibs"

$sdkDir = $env:ANDROID_HOME
if (-not $sdkDir) { $sdkDir = $env:ANDROID_SDK_ROOT }
if (-not $sdkDir) {
    $localProps = Join-Path $rootDir "local.properties"
    if (Test-Path $localProps) {
        $line = Get-Content $localProps | Where-Object { $_ -match "^sdk\.dir=" } | Select-Object -First 1
        if ($line) {
            $sdkDir = ($line -replace "^sdk\.dir=", "") -replace "\\\\", "\" -replace "\\:", ":"
        }
    }
}

$ndkDir = $env:ANDROID_NDK_HOME
if (-not $ndkDir -and $sdkDir) {
    $ndkBase = Join-Path $sdkDir "ndk"
    if (Test-Path $ndkBase) {
        $ndkDir = (Get-ChildItem $ndkBase -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
    }
}
if (-not $ndkDir -or -not (Test-Path $ndkDir)) {
    throw "Android NDK not found. Install NDK (Side by side) via Android Studio SDK Manager."
}

$binDir = Join-Path $ndkDir "toolchains\llvm\prebuilt\windows-x86_64\bin"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_AR = Join-Path $binDir "llvm-ar.exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = Join-Path $binDir "aarch64-linux-android26-clang.cmd"
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR = Join-Path $binDir "llvm-ar.exe"
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER = Join-Path $binDir "armv7a-linux-androideabi26-clang.cmd"

$useStable = $false
if (Get-Command rustup -ErrorAction SilentlyContinue) {
    $tc = rustup toolchain list 2>$null
    if ($tc -match "^stable") {
        $useStable = $true
        rustup target add --toolchain stable aarch64-linux-android armv7-linux-androideabi | Out-Null
    } else {
        rustup target add aarch64-linux-android armv7-linux-androideabi | Out-Null
    }
}

Push-Location $rustDir
try {
    if ($useStable) { cargo +stable build --release --target aarch64-linux-android } else { cargo build --release --target aarch64-linux-android }
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    if ($useStable) { cargo +stable build --release --target armv7-linux-androideabi } else { cargo build --release --target armv7-linux-androideabi }
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    $arm64Out = Join-Path $jniLibs "arm64-v8a"
    $arm32Out = Join-Path $jniLibs "armeabi-v7a"
    New-Item -ItemType Directory -Force -Path $arm64Out, $arm32Out | Out-Null

    Copy-Item -Force "target\aarch64-linux-android\release\libsanfile_core.so" (Join-Path $arm64Out "libsanfile_core.so")
    Copy-Item -Force "target\armv7-linux-androideabi\release\libsanfile_core.so" (Join-Path $arm32Out "libsanfile_core.so")

    Write-Host "Built and copied libsanfile_core.so for arm64-v8a and armeabi-v7a."
} finally {
    Pop-Location
}
