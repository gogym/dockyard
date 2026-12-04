<#
.SYNOPSIS
DockYard frontend (dockyard-web) image build & push script (Windows / PowerShell edition)

.DESCRIPTION
Functionally equivalent to deploy/build-and-push-frontend.sh, designed for Windows.
Runs natively in PowerShell, no WSL or Git Bash required.
The dockyard-web Dockerfile is a self-contained multi-stage build (npm runs
inside the image), so no local Node is required.

Usage: .\build-and-push-frontend.ps1 [command] [--mode <env>] [--tag <version>]
Examples:
  .\build-and-push-frontend.ps1                    # build & push (production, latest)
  .\build-and-push-frontend.ps1 --mode preview     # preview mode build & push
  .\build-and-push-frontend.ps1 --mode development # development mode build & push
  .\build-and-push-frontend.ps1 --tag v1.0.0       # build & push v1.0.0
  .\build-and-push-frontend.ps1 build --mode preview --tag v1.0.0-rc1  # build only
  .\build-and-push-frontend.ps1 push --tag v1.0.0  # push only
  .\build-and-push-frontend.ps1 help               # show help

NOTE: This script is pure ASCII to avoid encoding issues on PowerShell 5.1.
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Command = 'all',

    [ValidateSet('production', 'preview', 'development')]
    [string]$Mode = 'production',

    [string]$Tag = 'latest',

    [switch]$Help,

    # Collects tokens that PowerShell could not bind to a declared
    # parameter (e.g. bash-style '--tag v1.0.0' / '--mode preview').
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$RemainingArgs = @()
)

$ErrorActionPreference = 'Stop'

# ==================== BASH-STYLE ARG PARSING ====================
# PowerShell understands '-Tag' / '-Mode'; bash-style '--tag v1.0.0' binds
# '--tag' to the first positional parameter and puts the rest into
# RemainingArgs. Re-parse them here before anything else uses $Tag / $Mode.
$tokens = [System.Collections.Generic.List[string]]::new()
if ($Command -like '--*') {
    $tokens.Add($Command)
    $Command = ''
}
foreach ($t in $RemainingArgs) { $tokens.Add($t) }

if ($tokens.Count -gt 0) {
    $newCommand = ''
    for ($i = 0; $i -lt $tokens.Count; $i++) {
        $t = $tokens[$i]
        switch ($t) {
            '--mode' {
                $i++
                if ($i -ge $tokens.Count) { throw '--mode requires a value (production | preview | development)' }
                $Mode = $tokens[$i]
            }
            '--tag' {
                $i++
                if ($i -ge $tokens.Count) { throw '--tag requires a value (e.g. v1.0.0)' }
                $Tag = $tokens[$i]
            }
            '--help' { $Help = $true }
            default {
                if ($t -like '--*') { throw "Unknown option: $t" }
                if ($newCommand) { throw "Unexpected argument: $t" }
                $newCommand = $t
            }
        }
    }

    if ($newCommand) {
        if ($newCommand -notin @('all', 'build', 'push', 'help')) {
            throw "Unknown command: $newCommand (expected all | build | push | help)"
        }
        $Command = $newCommand
    }

    # Validate mode after bash-style binding (ValidateSet only covers
    # PowerShell-style -Mode parameter).
    if ($Mode -notin @('production', 'preview', 'development')) {
        throw "Invalid mode: $Mode (expected production | preview | development)"
    }
}

if (-not $Command) { $Command = 'all' }

# ==================== CONFIG ====================
$ScriptDir = $PSScriptRoot
$ProjectDir = Split-Path -Parent $ScriptDir
$Registry = 'ccr.ccs.tencentyun.com/sidu'

# Image name matches the compose service name so deploy-from-registry.sh
# can pull it directly. Frontend lives inside this repository.
$ImageName = 'dockyard-web'
$FrontendProjectDir = Join-Path $ProjectDir 'dockyard-web'
# Dockerfile and nginx.conf live under deploy/dockyard-web/, build context = repo root
$DockerfilePath = Join-Path $ProjectDir 'deploy\dockyard-web\Dockerfile'
$ImageTag = $Tag
# Build mode passed to Dockerfile as BUILD_MODE (production | preview | development)
$BuildMode = $Mode

# Load .env (if exists) - registry credentials & override REGISTRY
function Read-EnvFile {
    $envFile = Join-Path $ScriptDir '.env'
    if (-not (Test-Path $envFile)) {
        Write-Warn '.env file not found. Using default registry.'
        return
    }
    Get-Content $envFile | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#')) {
            $idx = $line.IndexOf('=')
            if ($idx -gt 0) {
                $key = $line.Substring(0, $idx).Trim()
                $value = $line.Substring($idx + 1).Trim()
                Set-Item -Path "Env:$key" -Value $value
            }
        }
    }
    if ($env:REGISTRY) { $script:Registry = $env:REGISTRY.TrimEnd('/') }
}

# ==================== OUTPUT HELPERS ====================
function Write-Step { param([string]$Msg) Write-Host "[STEP] $Msg" -ForegroundColor Cyan }
function Write-Info { param([string]$Msg) Write-Host "[INFO] $Msg" -ForegroundColor Green }
function Write-Warn { param([string]$Msg) Write-Host "[WARN] $Msg" -ForegroundColor Yellow }
function Write-Err  { param([string]$Msg) Write-Host "[ERROR] $Msg" -ForegroundColor Red }

# ==================== FUNCTIONS ====================
# Check required tools and project files
function Test-Requirements {
    Write-Step 'Checking required tools...'

    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        Write-Err 'Docker is not installed. Please install Docker Desktop first.'
        throw 'docker not found'
    }

    $pkgJson = Join-Path $FrontendProjectDir 'package.json'
    if (-not (Test-Path $pkgJson)) {
        Write-Err "Frontend package.json not found: $pkgJson"
        throw 'package.json not found'
    }

    if (-not (Test-Path $DockerfilePath)) {
        Write-Err "Dockerfile not found: $DockerfilePath"
        throw 'Dockerfile not found'
    }

    Write-Info 'All tools are ready.'
    Write-Info "Docker version: $(docker --version)"
    Write-Info "Frontend project: $FrontendProjectDir"
    Write-Info "Build mode: $BuildMode"
    Write-Info "Image tag: $ImageTag"
}

# Login to Docker registry
function Invoke-RegistryLogin {
    Write-Step 'Logging in to Docker registry...'

    Read-EnvFile

    $user = $env:REGISTRY_USERNAME
    $pass = $env:REGISTRY_PASSWORD

    if ($user -and $pass) {
        Write-Info 'Using credentials from .env...'
        $pass | docker login $Registry -u $user --password-stdin
        if ($LASTEXITCODE -ne 0) {
            Write-Err 'Docker registry login failed.'
            throw 'docker login failed'
        }
        Write-Info 'Docker registry login succeeded.'
    } else {
        Write-Warn 'No registry credentials configured.'
        Write-Info 'Configure REGISTRY_USERNAME and REGISTRY_PASSWORD in .env,'
        Write-Info "or login manually: docker login $Registry"
        $answer = Read-Host 'Continue? (y/n)'
        if ($answer -notmatch '^[Yy]') {
            exit 1
        }
    }
}

# Build frontend Docker image
function Invoke-BuildImage {
    Write-Step 'Building frontend Docker image...'

    $fullImage = "$Registry/$ImageName`:$ImageTag"
    Write-Info "Building Docker image: $fullImage"
    Write-Info "Build mode: $BuildMode"
    Write-Info "Project dir: $FrontendProjectDir"
    Write-Info "Dockerfile: $DockerfilePath"

    # Dockerfile and nginx.conf are under deploy/dockyard-web/, use repo root as build context
    Push-Location $ProjectDir
    try {
        docker build --build-arg "BUILD_MODE=$BuildMode" -f $DockerfilePath -t $fullImage .
        if ($LASTEXITCODE -ne 0) {
            Write-Err 'Docker build failed for frontend image.'
            throw "docker build failed, exit code: $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }

    Write-Info "Frontend image built successfully: $fullImage"
}

# Push image to registry
function Invoke-PushImage {
    Write-Step 'Pushing image to registry...'

    $fullImage = "$Registry/$ImageName`:$ImageTag"
    Write-Info "Pushing frontend image: $fullImage"
    docker push $fullImage
    if ($LASTEXITCODE -ne 0) {
        Write-Err 'Docker push failed for frontend image.'
        throw "docker push failed, exit code: $LASTEXITCODE"
    }
    Write-Info 'Frontend image pushed successfully.'
}

# Build and push
function Invoke-BuildAndPush {
    Write-Info '========================================='
    Write-Info 'Building and pushing frontend image'
    Write-Info "Build mode: $BuildMode"
    Write-Info "Image tag: $ImageTag"
    Write-Info '========================================='

    Test-Requirements
    Invoke-RegistryLogin
    Invoke-BuildImage
    Invoke-PushImage

    Write-Info '========================================='
    Write-Info 'Build and push completed!'
    Write-Info '========================================='
    Write-Info "Frontend image: $Registry/$ImageName`:$ImageTag"
    Write-Info ''
    Write-Info 'To deploy, run on the server:'
    Write-Info '  cd deploy'
    Write-Info "  ./deploy-from-registry.sh update dockyard-web --tag $ImageTag"
    Write-Info '========================================='
}

# Show help
function Show-Help {
    Write-Host 'DockYard frontend (dockyard-web) image build & push script (Windows edition)'
    Write-Host ''
    Write-Host 'Usage: .\build-and-push-frontend.ps1 [command] [--mode <env>] [--tag <version>]'
    Write-Host ''
    Write-Host 'Commands:'
    Write-Host '  all       - build and push frontend image (default)'
    Write-Host '  build     - build frontend image only (no push)'
    Write-Host '  push      - push an already built image'
    Write-Host '  help      - show this help'
    Write-Host ''
    Write-Host 'Options:'
    Write-Host '  --mode <env>    - build mode: production (default), preview, development'
    Write-Host '                    maps to Dockerfile BUILD_MODE / vite mode (see dockyard-web/package.json)'
    Write-Host '  --tag <version> - image tag, default latest'
    Write-Host ''
    Write-Host 'Note: bash-style options (--mode/--tag) and PowerShell-style options'
    Write-Host '(-Mode/-Tag) are both accepted.'
    Write-Host ''
    Write-Host 'Examples:'
    Write-Host '  .\build-and-push-frontend.ps1                    # production, latest'
    Write-Host '  .\build-and-push-frontend.ps1 --mode preview     # preview mode'
    Write-Host '  .\build-and-push-frontend.ps1 --mode development # development mode'
    Write-Host '  .\build-and-push-frontend.ps1 --tag v1.0.0       # v1.0.0'
    Write-Host '  .\build-and-push-frontend.ps1 build --mode preview --tag v1.0.0-rc1'
    Write-Host '  .\build-and-push-frontend.ps1 push --tag v1.0.0  # push only'
    Write-Host ''
    Write-Host 'Frontend project path:'
    Write-Host "  $FrontendProjectDir"
    Write-Host ''
}

# ==================== MAIN ====================
function Main {
    if ($Help) {
        Show-Help
        return
    }

    switch ($Command) {
        'all' { Invoke-BuildAndPush }
        'build' {
            Write-Info '========================================='
            Write-Info 'Building frontend image'
            Write-Info "Build mode: $BuildMode"
            Write-Info "Image tag: $ImageTag"
            Write-Info '========================================='
            Test-Requirements
            Invoke-BuildImage
            Write-Info "Frontend image built: $Registry/$ImageName`:$ImageTag"
        }
        'push' {
            Write-Info '========================================='
            Write-Info 'Pushing image'
            Write-Info "Image tag: $ImageTag"
            Write-Info '========================================='
            Test-Requirements
            Invoke-RegistryLogin
            Invoke-PushImage
            Write-Info 'Push completed.'
        }
        'help' { Show-Help }
        default { throw "Unknown command: $Command (expected all | build | push | help)" }
    }
}

try {
    Main
} catch {
    Write-Err "Execution failed: $($_.Exception.Message)"
    exit 1
}
