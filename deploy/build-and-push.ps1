<#
.SYNOPSIS
DockYard backend image build & push script (Windows / PowerShell edition)

.DESCRIPTION
Functionally equivalent to deploy/build-and-push.sh, designed for Windows.
Runs natively in PowerShell, no WSL or Git Bash required.
The dockyard-server Dockerfile is a self-contained multi-stage build, so no
local JDK/Maven is required (Maven runs inside the image).

Usage: .\build-and-push.ps1 <service-name> [all|build|push|list|help] [image-tag]
Examples:
  .\build-and-push.ps1 dockyard-server                  # build & push latest
  .\build-and-push.ps1 dockyard-server all v1.0.0       # build & push v1.0.0
  .\build-and-push.ps1 dockyard-server build latest     # build only
  .\build-and-push.ps1 dockyard-server push latest      # push only
  .\build-and-push.ps1 list                             # list available services
  .\build-and-push.ps1 help                             # show help

NOTE: This script is pure ASCII to avoid encoding issues on PowerShell 5.1.
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Service = '',

    [Parameter(Position = 1)]
    [ValidateSet('all', 'build', 'push', 'list', 'help')]
    [string]$Command = 'all',

    [Parameter(Position = 2)]
    [string]$Tag = 'latest'
)

$ErrorActionPreference = 'Stop'

# ==================== CONFIG ====================
$ScriptDir = $PSScriptRoot
$ProjectDir = Split-Path -Parent $ScriptDir
$Registry = 'ccr.ccs.tencentyun.com/sidu'
$ImageTag = $Tag

# Normalize service name: accept ".\dockyard-server\", "./dockyard-server/" etc.
$ServiceName = $Service.TrimEnd('\', '/')
if ($ServiceName -like '.\*') { $ServiceName = $ServiceName.Substring(2) }
if ($ServiceName -like './*') { $ServiceName = $ServiceName.Substring(2) }

$AvailableServices = @(
    'dockyard-server'
)

# Dockerfile path (relative to project root, build context = repo root)
$ServiceDockerfile = @{
    'dockyard-server' = 'deploy\dockyard-server\Dockerfile'
}

# ==================== OUTPUT HELPERS ====================
function Write-Step { param([string]$Msg) Write-Host "[STEP] $Msg" -ForegroundColor Cyan }
function Write-Info { param([string]$Msg) Write-Host "[INFO] $Msg" -ForegroundColor Green }
function Write-Warn { param([string]$Msg) Write-Host "[WARN] $Msg" -ForegroundColor Yellow }
function Write-Err  { param([string]$Msg) Write-Host "[ERROR] $Msg" -ForegroundColor Red }

# ==================== FUNCTIONS ====================
# List all available services
function Show-Services {
    Write-Host ''
    Write-Host 'Available services:'
    Write-Host ''
    foreach ($s in $AvailableServices) {
        $dockerfile = Join-Path $ProjectDir $ServiceDockerfile[$s]
        if (Test-Path $dockerfile) {
            Write-Host "  [OK] $s" -ForegroundColor Green
        } else {
            Write-Host "  [X] $s (Dockerfile missing)" -ForegroundColor Red
        }
    }
    Write-Host ''
    Write-Host 'Usage: .\build-and-push.ps1 <service-name> [all|build|push] [tag]'
}

# Check required tools
function Test-Requirements {
    Write-Step 'Checking required tools...'

    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        Write-Err 'Docker is not installed. Please install Docker Desktop first.'
        throw 'docker not found'
    }

    Write-Info 'All tools are ready.'
    Write-Info "Docker version: $(docker --version)"
}

# Read .env file (+ DEPLOY_ENV overlay) and load environment variables
function Read-EnvFile {
    $envFile = Join-Path $ScriptDir '.env'
    if (-not (Test-Path $envFile)) {
        Write-Warn '.env file not found. Using default registry.'
    } else {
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
    }
    $deployEnv = [Environment]::GetEnvironmentVariable('DEPLOY_ENV')
    if ($deployEnv) {
        $overlay = Join-Path $ScriptDir (".env." + $deployEnv)
        if (Test-Path $overlay) {
            Get-Content $overlay | ForEach-Object {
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
        }
    }
    if ($env:REGISTRY) {
        $script:Registry = $env:REGISTRY.TrimEnd('/')
    }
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

# Build Docker image (multi-stage: Maven runs inside the image, no local JDK needed)
function Invoke-BuildImage {
    Write-Step "Building $ServiceName Docker image..."

    $dockerfile = Join-Path $ProjectDir $ServiceDockerfile[$ServiceName]
    if (-not (Test-Path $dockerfile)) {
        Write-Err "Dockerfile not found: $dockerfile"
        throw 'Dockerfile not found'
    }

    $fullImage = "$Registry/$ServiceName`:$ImageTag"
    Write-Info "Building Docker image: $fullImage"
    Write-Info "Dockerfile: $dockerfile"

    # Use project root as build context
    Push-Location $ProjectDir
    try {
        docker build -f $dockerfile -t $fullImage .
        if ($LASTEXITCODE -ne 0) {
            Write-Err "Docker build failed for $ServiceName."
            throw "docker build failed, exit code: $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }

    Write-Info "Docker image built successfully: $fullImage"
}

# Push image to registry
function Invoke-PushImage {
    Write-Step 'Pushing image to registry...'

    $fullImage = "$Registry/$ServiceName`:$ImageTag"
    Write-Info "Pushing image: $fullImage"
    docker push $fullImage
    if ($LASTEXITCODE -ne 0) {
        Write-Err "Docker push failed for $ServiceName."
        throw "docker push failed, exit code: $LASTEXITCODE"
    }
    Write-Info "Docker image pushed successfully: $fullImage"
}

# Build and push
function Invoke-BuildAndPush {
    Write-Info '========================================='
    Write-Info "Building and pushing $ServiceName"
    Write-Info "Image tag: $ImageTag"
    Write-Info '========================================='

    Test-Requirements
    Read-EnvFile
    Invoke-RegistryLogin
    Invoke-BuildImage
    Invoke-PushImage

    Write-Info '========================================='
    Write-Info 'Build and push completed!'
    Write-Info '========================================='
    Write-Info "Image: $Registry/$ServiceName`:$ImageTag"
    Write-Info ''
    Write-Info 'To deploy, run on the server:'
    Write-Info '  cd deploy'
    Write-Info "  ./deploy-from-registry.sh update $ServiceName --tag $ImageTag"
    Write-Info '========================================='
}

# Show help
function Show-Help {
    Write-Host 'DockYard backend image build & push script (Windows edition)'
    Write-Host ''
    Write-Host 'Usage: .\build-and-push.ps1 <service-name> [command] [image-tag]'
    Write-Host ''
    Write-Host 'Arguments:'
    Write-Host '  service-name - required, the service to build (see list below)'
    Write-Host '                 ".\dockyard-server\" style paths are accepted'
    Write-Host ''
    Write-Host 'Commands:'
    Write-Host '  all       - build and push image (default)'
    Write-Host '  build     - build image only (no push)'
    Write-Host '  push      - push an already built image'
    Write-Host '  list      - list available services'
    Write-Host '  help      - show this help'
    Write-Host ''
    Write-Host 'Image tag:'
    Write-Host '  optional, default is latest'
    Write-Host '  e.g. .\build-and-push.ps1 dockyard-server all v1.0.0'
    Write-Host ''
    Write-Host 'Available services:'
    foreach ($s in $AvailableServices) {
        Write-Host "  $s"
    }
    Write-Host ''
    Write-Host 'Examples:'
    Write-Host '  .\build-and-push.ps1 dockyard-server                  # build & push latest'
    Write-Host '  .\build-and-push.ps1 dockyard-server all v1.0.0       # build & push v1.0.0'
    Write-Host '  .\build-and-push.ps1 dockyard-server build latest     # build only'
    Write-Host '  .\build-and-push.ps1 dockyard-server push latest      # push only'
    Write-Host '  .\build-and-push.ps1 list                             # list services'
    Write-Host ''
    Write-Host 'Configuration:'
    Write-Host '  Set registry credentials in the .env file:'
    Write-Host '  REGISTRY_USERNAME=your_username'
    Write-Host '  REGISTRY_PASSWORD=your_password'
    Write-Host ''
}

# ==================== MAIN ====================
function Main {
    # Handle no argument or help
    if (-not $ServiceName -or $ServiceName -in @('help', '--help', '-h')) {
        Show-Help
        return
    }

    # Handle list command
    if ($ServiceName -eq 'list') {
        Show-Services
        return
    }

    # Validate service name
    if ($ServiceName -notin $AvailableServices) {
        Write-Err "Unknown service: $ServiceName"
        Show-Services
        exit 1
    }

    switch ($Command) {
        'all' { Invoke-BuildAndPush }
        'build' {
            Write-Info '========================================='
            Write-Info "Building $ServiceName image"
            Write-Info "Image tag: $ImageTag"
            Write-Info '========================================='
            Test-Requirements
            Read-EnvFile
            Invoke-BuildImage
            Write-Info "Image built: $Registry/$ServiceName`:$ImageTag"
        }
        'push' {
            Write-Info '========================================='
            Write-Info "Pushing $ServiceName image"
            Write-Info "Image tag: $ImageTag"
            Write-Info '========================================='
            Test-Requirements
            Invoke-RegistryLogin
            Invoke-PushImage
            Write-Info 'Push completed.'
        }
        default { Show-Help }
    }
}

try {
    Main
} catch {
    Write-Err "Execution failed: $($_.Exception.Message)"
    exit 1
}
