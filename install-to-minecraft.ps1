# Builds Inky Client and installs it into the Minecraft mods folder.
#
# Replacing the jar while Minecraft is running crashes the game with
# "Failed to load class file ... ZipFile invalid LOC header": the game keeps the jar open and
# reads classes from it lazily. This script refuses to install while Minecraft is open, and swaps
# the jar in with a single rename so a half-written file is never visible.

param(
    [string]$ModsDir = (Join-Path $env:APPDATA ".minecraft\mods"),
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$project = $PSScriptRoot
$jarName = "inky-client-4.0.0.jar"
$built = Join-Path $project "build\libs\$jarName"
$target = Join-Path $ModsDir $jarName

function Test-MinecraftRunning {
    # A Minecraft window, or any Java process that has the installed jar open.
    $java = Get-Process java, javaw -ErrorAction SilentlyContinue
    if ($java | Where-Object { $_.MainWindowTitle -like "Minecraft*" }) { return $true }
    if (Test-Path $target) {
        try {
            $stream = [System.IO.File]::Open($target, 'Open', 'ReadWrite', 'None')
            $stream.Close()
        } catch {
            return $true
        }
    }
    return $false
}

if (Test-MinecraftRunning) {
    Write-Host "Minecraft is running. Close it first, then run this again." -ForegroundColor Yellow
    Write-Host "(Replacing the jar while the game is open crashes it.)"
    exit 1
}

if (-not $SkipBuild) {
    Write-Host "Building Inky Client..."
    Push-Location $project
    try {
        & .\gradlew.bat build --offline -q
        if ($LASTEXITCODE -ne 0) { throw "Build failed (exit code $LASTEXITCODE)." }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path $built)) { throw "No built jar at $built" }
if (-not (Test-Path $ModsDir)) { New-Item -ItemType Directory -Path $ModsDir | Out-Null }

# Copy next to the target first, then rename over it in one step.
$temp = Join-Path $ModsDir ".$jarName.installing"
Copy-Item -LiteralPath $built -Destination $temp -Force
Move-Item -LiteralPath $temp -Destination $target -Force

$size = [math]::Round((Get-Item $target).Length / 1KB)
Write-Host "Installed $jarName ($size KB) to $ModsDir" -ForegroundColor Green
