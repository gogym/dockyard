<#
.SYNOPSIS
DockYard image build (and optional push) script (Windows / PowerShell edition).
DockYard 镜像构建（可选推送）脚本（Windows / PowerShell 版）。

.DESCRIPTION
Functionally equivalent to deploy/build.sh. Multi-stage builds run Maven/npm
inside Docker, so no JDK/Node is required on the build host.
功能与 deploy/build.sh 等价。多阶段构建在 Docker 内执行 Maven/npm，构建机无需 JDK/Node。

Usage:
  .\build.ps1                            # build server + web (tag latest)
  .\build.ps1 server                     # build the server image only
  .\build.ps1 all --tag v1.0.0           # bash-style flags are accepted too
  .\build.ps1 all --tag v1.0.0 --push
  .\build.ps1 web --no-push

Push policy:
  REGISTRY set in deploy\.env (plus REGISTRY_USERNAME / REGISTRY_PASSWORD)
  -> build + docker login + push. REGISTRY unset -> local tags
  dockyard-server:<tag> / dockyard-web:<tag> only, which docker-compose.yml
  picks up as-is (source-build deploy mode).
推送策略：
  deploy\.env 配置 REGISTRY（及 REGISTRY_USERNAME / REGISTRY_PASSWORD）->
  构建 + docker login + 推送；未配置 REGISTRY -> 仅打本地 tag
  dockyard-server:<tag> / dockyard-web:<tag>，docker-compose.yml 原样使用
  （源码构建部署模式）。

NOTE: This script is saved as UTF-8 with BOM so Chinese comments display
correctly on PowerShell 5.1. Runtime output stays English/ASCII.
注意：本文件以 UTF-8 with BOM 保存，PowerShell 5.1 下中文注释正常显示；
运行时输出保持英文 ASCII。
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Target = 'all',

    [string]$Tag = 'latest',

    [switch]$Push,

    [switch]$NoPush,

    # Collects tokens that PowerShell could not bind to a declared parameter
    # (e.g. bash-style '--tag v1.0.0').
    # 收集 PowerShell 未能绑定到已声明参数的 token（如 bash 风格 '--tag v1.0.0'）。
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$RemainingArgs = @()
)

$ErrorActionPreference = 'Stop'

# ==================== BASH-STYLE ARG PARSING / bash 风格参数解析 ====================
# PowerShell binds an unknown dashed token to the first positional parameter
# and puts the rest into RemainingArgs, so re-parse them here.
# PowerShell 会把未知的 --token 绑定到第一个位置参数、其余落入
# RemainingArgs，因此在此重新解析。
$tokens = [System.Collections.Generic.List[string]]::new()
if ($Target -like '--*') {
    $tokens.Add($Target)
    $Target = 'all'
}
foreach ($t in $RemainingArgs) { $tokens.Add($t) }

$i = 0
while ($i -lt $tokens.Count) {
    $t = $tokens[$i]
    switch ($t) {
        '--tag' {
            $i++
            if ($i -ge $tokens.Count) { throw '--tag requires a value (e.g. v1.0.0)' }
            $Tag = $tokens[$i]
        }
        '--push' { $Push = $true }
        '--no-push' { $NoPush = $true }
        '--help' { $Target = 'help' }
        'all' { $Target = 'all' }
        'server' { $Target = 'server' }
        'web' { $Target = 'web' }
        default { throw "Unknown argument: $t (expected all | server | web | --tag | --push | --no-push)" }
    }
    $i++
}

if ($Target -notin @('all', 'server', 'web', 'help')) {
    throw "Unknown target: $Target (expected all | server | web | help)"
}
if (-not $Tag) { throw '--tag requires a non-empty value' }

# ==================== CONFIG / 配置 ====================
$ScriptDir = $PSScriptRoot
$ProjectDir = Split-Path -Parent $ScriptDir

$ServerImageName = 'dockyard-server'
$WebImageName = 'dockyard-web'
$ImageTag = $Tag
$DoPush = $false

# ==================== OUTPUT HELPERS / 输出辅助 ====================
function Write-Step { param([string]$Msg) Write-Host "[STEP] $Msg" -ForegroundColor Cyan }
function Write-Info { param([string]$Msg) Write-Host "[INFO] $Msg" -ForegroundColor Green }
function Write-Warn { param([string]$Msg) Write-Host "[WARN] $Msg" -ForegroundColor Yellow }
function Write-Err  { param([string]$Msg) Write-Host "[ERROR] $Msg" -ForegroundColor Red }

# ==================== FUNCTIONS / 函数 ====================
# Parse a KEY=VALUE .env file into process environment variables
# 解析 KEY=VALUE 格式的 .env 文件并注入进程环境变量
function Parse-EnvFile {
    param([string]$Path)
    Get-Content -Path $Path -Encoding UTF8 | ForEach-Object {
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

# Load deploy\.env (+ overlay when DEPLOY_ENV is set): REGISTRY & credentials
# 加载 deploy\.env（存在 DEPLOY_ENV 时叠加对应覆盖文件）：REGISTRY 与登录凭据
function Read-EnvFile {
    $envFile = Join-Path $ScriptDir '.env'
    if (Test-Path $envFile) { Parse-EnvFile -Path $envFile }
    $deployEnv = [Environment]::GetEnvironmentVariable('DEPLOY_ENV')
    if ($deployEnv) {
        $overlay = Join-Path $ScriptDir (".env." + $deployEnv)
        if (Test-Path $overlay) { Parse-EnvFile -Path $overlay }
    }
    if (-not $env:REGISTRY) { $env:REGISTRY = '' }
    # tolerate a trailing slash / 容忍末尾多余的斜杠
    $env:REGISTRY = $env:REGISTRY.TrimEnd('/')
    if (-not $env:IMAGE_TAG) { $env:IMAGE_TAG = 'latest' }
}

function Test-Requirements {
    Write-Step 'Checking required tools...'
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        Write-Err 'Docker is not installed. Please install Docker Desktop first.'
        throw 'docker not found'
    }
    Write-Info "Docker version: $(docker --version)"
}

function Get-FullImage {
    param([string]$Name)
    if ($env:REGISTRY) {
        return "$($env:REGISTRY)/${Name}:${ImageTag}"
    }
    return "${Name}:${ImageTag}"
}

function Invoke-RegistryLogin {
    if (-not $env:REGISTRY) { return }
    $user = $env:REGISTRY_USERNAME
    $pass = $env:REGISTRY_PASSWORD
    if ($user -and $pass) {
        Write-Step "Logging in to Docker registry $($env:REGISTRY)..."
        $pass | docker login $env:REGISTRY -u $user --password-stdin
        if ($LASTEXITCODE -ne 0) {
            Write-Err 'Docker registry login failed.'
            throw 'docker login failed'
        }
        Write-Info 'Registry login succeeded.'
    } else {
        Write-Warn 'REGISTRY is set but REGISTRY_USERNAME/REGISTRY_PASSWORD are not.'
        Write-Info 'If you already logged in manually (docker login), push may still work.'
    }
}

function Invoke-Build {
    param([string]$TargetName)
    $name = if ($TargetName -eq 'server') { $ServerImageName } else { $WebImageName }
    $dockerfile = if ($TargetName -eq 'server') { 'deploy/Dockerfile.server' } else { 'deploy/Dockerfile.web' }
    $image = Get-FullImage -Name $name

    Write-Step "Building $TargetName image: $image"
    Write-Info "Dockerfile: $dockerfile"
    Write-Info "Context: $ProjectDir (multi-stage build: Maven/npm run inside Docker)"

    docker build -f (Join-Path $ProjectDir $dockerfile) -t $image $ProjectDir
    if ($LASTEXITCODE -ne 0) {
        Write-Err "docker build failed for $TargetName."
        throw 'docker build failed'
    }
    Write-Info "$TargetName image built: $image"
}

function Invoke-Push {
    param([string]$TargetName)
    $name = if ($TargetName -eq 'server') { $ServerImageName } else { $WebImageName }
    $image = Get-FullImage -Name $name

    Write-Step "Pushing $image..."
    docker push $image
    if ($LASTEXITCODE -ne 0) {
        Write-Err "docker push failed for $TargetName."
        throw 'docker push failed'
    }
    Write-Info "Pushed: $image"
}

function Show-Help {
    Write-Host 'DockYard image build script (multi-stage: Maven/npm run inside Docker)'
    Write-Host ''
    Write-Host 'Usage: .\build.ps1 [all|server|web] [--tag <version>] [--push] [--no-push]'
    Write-Host ''
    Write-Host 'Targets:'
    Write-Host '  all      build server + web (default)'
    Write-Host '  server   build dockyard-server image only'
    Write-Host '  web      build dockyard-web image only'
    Write-Host ''
    Write-Host 'Options:'
    Write-Host '  --tag <version>   image tag (default: latest)'
    Write-Host '  --push            push after build'
    Write-Host '  --no-push         build only, never push'
    Write-Host ''
    Write-Host 'Push policy:'
    Write-Host '  By default pushing happens when REGISTRY is configured in deploy\.env'
    Write-Host '  (with REGISTRY_USERNAME / REGISTRY_PASSWORD). Without REGISTRY only'
    Write-Host '  local tags dockyard-server:<tag> / dockyard-web:<tag> are created,'
    Write-Host '  which docker-compose.yml picks up as-is (source-build deploy mode).'
    Write-Host ''
    Write-Host 'Examples:'
    Write-Host '  .\build.ps1                            # server + web, tag latest'
    Write-Host '  .\build.ps1 server                     # server only'
    Write-Host '  .\build.ps1 all --tag v1.0.0 --push    # build both and push'
    Write-Host '  .\build.ps1 web --no-push              # web only, never push'
}

# ==================== MAIN / 主流程 ====================
if ($Target -eq 'help') { Show-Help; exit 0 }

Read-EnvFile

# Decide push behavior: explicit flags win, otherwise follow REGISTRY
# 推送行为决策：显式旗标优先，否则跟随 REGISTRY 配置
if ($Push) {
    $DoPush = $true
} elseif ($NoPush) {
    $DoPush = $false
} else {
    $DoPush = [bool]$env:REGISTRY
}

Test-Requirements

$targets = if ($Target -eq 'all') { @('server', 'web') } else { @($Target) }

foreach ($t in $targets) {
    Write-Host '========================================='
    Write-Info "Building DockYard $t image (tag: $ImageTag)"
    Write-Host '========================================='
    Invoke-Build -TargetName $t
}

if ($DoPush) {
    Invoke-RegistryLogin
    foreach ($t in $targets) { Invoke-Push -TargetName $t }
}

Write-Host '========================================='
Write-Info 'Done.'
if ($DoPush) {
    Write-Info "Deploy on the server:  cd deploy && ./deploy.sh update --tag $ImageTag"
} else {
    Write-Info 'Deploy locally:        cd deploy && ./deploy.sh update'
}
Write-Host '========================================='
