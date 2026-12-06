param(
    [string[]]$Apps = @(
        "flash-vault",
        "vector-nav",
        "whatsapp",
        "telegram",
        "raster-pong",
        "atmos-dial",
        "orbit-dodge",
        "pulse-grid",
        "gemini",
        "chatgpt",
        "claude"
    )
)
$ErrorActionPreference = "Stop"

$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"
$root = $PSScriptRoot
$repoRoot = Split-Path -Parent $root
$cadrinPack = Join-Path $repoRoot "tools\cadrin-pack\cadrin_pack.py"
$python = "python"
$rustcSysroot = (& rustc --print sysroot).Trim()
$objcopy = Get-ChildItem -Path (Join-Path $rustcSysroot "lib\rustlib") -Recurse -Filter "llvm-objcopy.exe" |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $objcopy) {
    throw "llvm-objcopy.exe not found under rustc sysroot ($rustcSysroot). Run: rustup component add llvm-tools"
}

$assetsOut = Join-Path $repoRoot "app\src\main\assets\watch-apps"
$iconsDir = Join-Path $root "target\icons"

New-Item -ItemType Directory -Force -Path $assetsOut | Out-Null
New-Item -ItemType Directory -Force -Path $iconsDir | Out-Null

# Clean up legacy watch apps
foreach ($legacy in @("pulse-reply.wp2app", "deck-control.wp2app")) {
    $p = Join-Path $assetsOut $legacy
    if (Test-Path $p) { Remove-Item -Force $p }
}

# 1. Generate 96x96 PNG icons, dot-matrix bitmaps, and QR bitmaps, then run cadrin-pack bitmaps
& $python (Join-Path $root "gen_icons.py") $iconsDir
if ($LASTEXITCODE -ne 0) { throw "gen_icons.py failed" }
& $python (Join-Path $root "gen_dot_bitmaps.py")
if ($LASTEXITCODE -ne 0) { throw "gen_dot_bitmaps.py failed" }
& $python (Join-Path $root "gen_qr_bitmaps.py")
if ($LASTEXITCODE -ne 0) { throw "gen_qr_bitmaps.py failed" }

foreach ($bmpApp in @("whatsapp", "telegram", "atmos-dial", "vector-nav", "gemini", "chatgpt", "claude")) {
    & $python $cadrinPack bitmaps (Join-Path $root $bmpApp)
    if ($LASTEXITCODE -ne 0) { throw "cadrin-pack bitmaps failed for $bmpApp" }
}

# Clean display names for the .wp2app headers shown on CMF Watch Pro 2
$appSpecs = @{
    "flash-vault"  = @{ name = "Flash Vault";  version = "106" }
    "vector-nav"   = @{ name = "Vector Nav";   version = "124" }
    "whatsapp"     = @{ name = "WhatsApp";     version = "116" }
    "telegram"     = @{ name = "Telegram";     version = "116" }
    "raster-pong"  = @{ name = "Raster Pong";  version = "108" }
    "atmos-dial"   = @{ name = "Atmos Dial";   version = "105" }
    "orbit-dodge"  = @{ name = "Orbit Dodge";  version = "103" }
    "pulse-grid"   = @{ name = "Pulse Grid";   version = "103" }
    "gemini"       = @{ name = "Gemini";       version = "101" }
    "chatgpt"      = @{ name = "ChatGPT";      version = "101" }
    "claude"       = @{ name = "Claude";       version = "101" }
}

Push-Location $root
try {
    foreach ($app in $Apps) {
        $spec = $appSpecs[$app]
        if (-not $spec) { throw "Unknown app: $app" }

        $png = Join-Path $iconsDir "$app.png"
        $wp2icon = Join-Path $iconsDir "$app.wp2icon"
        & $python $cadrinPack icon $png $wp2icon
        if ($LASTEXITCODE -ne 0) { throw "cadrin-pack icon failed for $app" }

        $env:WP2_ICON = $wp2icon
        Write-Host "=== Building $app ('$($spec.name)' v$($spec.version)) with cadrin-sdk ==="
        & cargo build --release -p $app
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed for $app" }

        $elf = Join-Path $root "target\thumbv7em-none-eabi\release\$app"
        $bin = Join-Path $root "target\$app.bin"
        $outPkg = Join-Path $assetsOut "$app.wp2app"

        & $objcopy -O binary --set-section-flags .data=alloc,load,contents $elf $bin
        if ($LASTEXITCODE -ne 0) { throw "llvm-objcopy failed for $app" }

        if (Test-Path $outPkg) { Remove-Item -Force $outPkg }
        & $python $cadrinPack pack $bin --elf $elf --name $spec.name --version $spec.version -o $outPkg
        if ($LASTEXITCODE -ne 0) { throw "cadrin-pack pack failed for $app" }

        & $python $cadrinPack inspect $outPkg
        if ($LASTEXITCODE -ne 0) { throw "cadrin-pack inspect failed for $app" }
    }
} finally {
    Pop-Location
}
