param(
    [int]$LoaderVersion = 100
)
$ErrorActionPreference = "Stop"

$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"
$root = $PSScriptRoot
$repoRoot = Split-Path -Parent $root
$cadrinPack = Join-Path $repoRoot "tools\cadrin-pack\cadrin_pack.py"
$rustcSysroot = (& rustc --print sysroot).Trim()
$objcopy = Get-ChildItem -Path (Join-Path $rustcSysroot "lib\rustlib") -Recurse -Filter "llvm-objcopy.exe" |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $objcopy) {
    throw "llvm-objcopy.exe not found under $rustcSysroot"
}

$assetsOut = Join-Path $repoRoot "app\src\main\assets\watch-os"
New-Item -ItemType Directory -Force -Path $assetsOut | Out-Null

Push-Location $root
try {
    Write-Host "=== 1. Running Cadrin Watch OS host unit tests ==="
    & cargo test --workspace --target x86_64-pc-windows-msvc
    if ($LASTEXITCODE -ne 0) { throw "watch-os host tests failed" }

    Write-Host "=== 2. Building cadrin-loader (Cadrin Watch OS Launcher & Runtime) ==="
    & cargo build --release -p cadrin-loader
    if ($LASTEXITCODE -ne 0) { throw "cadrin-loader build failed" }

    $loaderElf = Join-Path $root "target\thumbv7em-none-eabi\release\cadrin-loader"
    $loaderBin = Join-Path $root "target\cadrin-loader.bin"
    $loaderPkg = Join-Path $assetsOut "cadrin-loader.wp2app"
    & $objcopy -O binary --set-section-flags .data=alloc,load,contents $loaderElf $loaderBin
    if ($LASTEXITCODE -ne 0) { throw "llvm-objcopy failed for cadrin-loader" }

    & python $cadrinPack pack $loaderBin --elf $loaderElf --kind loader --name "Cadrin OS" --version $LoaderVersion -o $loaderPkg
    if ($LASTEXITCODE -ne 0) { throw "cadrin-pack failed for cadrin-loader" }
    & python $cadrinPack inspect $loaderPkg
    if ($LASTEXITCODE -ne 0) { throw "cadrin-pack inspect failed for cadrin-loader" }

    Write-Host "=== 3. Building cadrin-stub (Cadrin JX402 Firmware Hook + Dot Dial Drawer Entry) ==="
    & cargo build --release -p cadrin-stub
    if ($LASTEXITCODE -ne 0) { throw "cadrin-stub build failed" }

    $stubElf = Join-Path $root "target\thumbv7em-none-eabi\release\cadrin-stub"
    $stubBin = Join-Path $root "target\cadrin-stub.bin"
    & $objcopy -O binary --set-section-flags .data=alloc,load,contents $stubElf $stubBin
    if ($LASTEXITCODE -ne 0) { throw "llvm-objcopy failed for cadrin-stub" }

    $stubSize = (Get-Item $stubBin).Length
    if ($stubSize -gt 0x6000) {
        throw "cadrin-stub.bin ($stubSize B) exceeds 0x6000 (24576 B) firmware stub ceiling"
    }
    Write-Host "OK: cadrin-stub.bin ($stubSize bytes / $([math]::Round($stubSize / 1024, 2)) KB, well within 24 KB ceiling)"
} finally {
    Pop-Location
}
