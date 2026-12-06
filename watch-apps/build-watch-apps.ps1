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
$sdkVenv = "D:\.AI-Lab\Anti-gravity\cmf-watch-sdk\.venv\Scripts"
$python = Join-Path $sdkVenv "python.exe"
$wp2apps = Join-Path $sdkVenv "wp2apps.exe"
$objcopy = "C:\Users\HP\.rustup\toolchains\stable-x86_64-pc-windows-msvc\lib\rustlib\x86_64-pc-windows-msvc\bin\llvm-objcopy.exe"
$assetsOut = "D:\.AI-Lab\CMF-APP\cadrin\app\src\main\assets\watch-apps"
$iconsDir = Join-Path $root "target\icons"

New-Item -ItemType Directory -Force -Path $assetsOut | Out-Null
New-Item -ItemType Directory -Force -Path $iconsDir | Out-Null

# Clean up removed watch apps
foreach ($legacy in @("pulse-reply.wp2app", "deck-control.wp2app")) {
    $p = Join-Path $assetsOut $legacy
    if (Test-Path $p) { Remove-Item -Force $p }
}

# 1. Generate official 96x96 PNG icons, dot-matrix bitmaps, and QR bitmaps
& $python (Join-Path $root "gen_icons.py") $iconsDir
& $python (Join-Path $root "gen_dot_bitmaps.py")
& $python (Join-Path $root "gen_qr_bitmaps.py")
& $python -m wp2apps.bitmaps (Join-Path $root "whatsapp")
& $python -m wp2apps.bitmaps (Join-Path $root "telegram")
& $python -m wp2apps.bitmaps (Join-Path $root "atmos-dial")
& $python -m wp2apps.bitmaps (Join-Path $root "vector-nav")
& $python -m wp2apps.bitmaps (Join-Path $root "gemini")
& $python -m wp2apps.bitmaps (Join-Path $root "chatgpt")
& $python -m wp2apps.bitmaps (Join-Path $root "claude")

# Clean human display names for the .wp2app headers (shown directly on CMF Watch Pro 2)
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
        & $python -m wp2apps.icon $png $wp2icon

        $env:WP2_ICON = $wp2icon
        Write-Host "=== Building $app ('$($spec.name)' v$($spec.version)) ==="
        & cargo build --release -p $app
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed for $app" }

        $elf = Join-Path $root "target\thumbv7em-none-eabi\release\$app"
        $bin = Join-Path $root "target\$app.bin"
        $outPkg = Join-Path $assetsOut "$app.wp2app"

        & $objcopy -O binary --set-section-flags .data=alloc,load,contents $elf $bin
        if ($LASTEXITCODE -ne 0) { throw "llvm-objcopy failed for $app" }

        if (Test-Path $outPkg) { Remove-Item -Force $outPkg }
        & $wp2apps pack $bin --elf $elf --name $spec.name --version $spec.version --output $outPkg
        if ($LASTEXITCODE -ne 0) { throw "wp2apps pack failed for $app" }

        $size = (Get-Item $outPkg).Length
        Write-Host "OK: $outPkg ($size bytes / $([math]::Ceiling($size / 1024)) KB)"
    }
} finally {
    Pop-Location
}
