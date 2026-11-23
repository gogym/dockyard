#!/usr/bin/env bash

# DockYard image build (and optional push) script.
# DockYard 镜像构建（可选推送）脚本。
# Multi-stage builds run Maven/npm inside Docker — no JDK/Node needed locally.
# 多阶段构建在 Docker 内执行 Maven/npm——本机无需 JDK/Node。
#
# Usage: ./build.sh [all|server|web] [--tag <version>] [--push] [--no-push]
# Note: must be executed with bash, not sh.
# 注意：必须用 bash 执行，不支持 sh。
#
# Push policy:
#   REGISTRY set in deploy/.env (plus REGISTRY_USERNAME/REGISTRY_PASSWORD)
#     -> build + docker login + push
#   REGISTRY unset -> local tags dockyard-server:<tag> / dockyard-web:<tag>
#     only, which docker-compose.yml picks up as-is (source-build deploy mode).
# 推送策略：
#   deploy/.env 配置 REGISTRY（及 REGISTRY_USERNAME/REGISTRY_PASSWORD）
#     -> 构建 + docker login + 推送
#   未配置 REGISTRY -> 仅打本地 tag dockyard-server:<tag> / dockyard-web:<tag>，
#     docker-compose.yml 原样使用（源码构建部署模式）。

set -e
set -o pipefail
set -u

error_handler() {
    local line_number="$1"
    local exit_code="${2:-1}"
    print_error "========================================="
    print_error "Build failed!"
    print_error "Error at line: ${line_number}"
    print_error "Exit code: ${exit_code}"
    print_error "========================================="
    print_error "Please check the output above and retry."
    exit ${exit_code}
}

trap 'error_handler ${LINENO} $?' ERR

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

print_info()  { echo -e "${GREEN}[INFO]${NC} $1"; }
print_warn()  { echo -e "${YELLOW}[WARN]${NC} $1"; }
print_error() { echo -e "${RED}[ERROR]${NC} $1"; }
print_step()  { echo -e "${BLUE}[STEP]${NC} $1"; }

# ==================== config / 配置 ====================
SCRIPT_DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
PROJECT_DIR="$(dirname "${SCRIPT_DIR}")"

SERVER_IMAGE_NAME="dockyard-server"
WEB_IMAGE_NAME="dockyard-web"
# ================================================

# Load deploy/.env (+ overlay when DEPLOY_ENV is set): REGISTRY & credentials
# 加载 deploy/.env（存在 DEPLOY_ENV 时叠加对应覆盖文件）：REGISTRY 与登录凭据
load_env() {
    if [ -f "${SCRIPT_DIR}/.env" ]; then
        set -a
        source "${SCRIPT_DIR}/.env"
        set +a
    fi
    if [ -n "${DEPLOY_ENV:-}" ] && [ -f "${SCRIPT_DIR}/.env.${DEPLOY_ENV}" ]; then
        set -a
        source "${SCRIPT_DIR}/.env.${DEPLOY_ENV}"
        set +a
    fi
    REGISTRY="${REGISTRY:-}"
    REGISTRY="${REGISTRY%/}"    # tolerate a trailing slash / 容忍末尾多余的斜杠
    IMAGE_TAG="${IMAGE_TAG:-latest}"
}

check_requirements() {
    print_step "Checking required tools..."
    if ! command -v docker &> /dev/null; then
        print_error "Docker is not installed. Please install Docker first."
        exit 1
    fi
    print_info "Docker version: $(docker --version)"
}

full_image() {
    local name="$1"
    if [ -n "$REGISTRY" ]; then
        echo "${REGISTRY}/${name}:${IMAGE_TAG}"
    else
        echo "${name}:${IMAGE_TAG}"
    fi
}

login_registry() {
    if [ -z "$REGISTRY" ]; then
        return 0
    fi
    if [ -n "${REGISTRY_USERNAME:-}" ] && [ -n "${REGISTRY_PASSWORD:-}" ]; then
        print_step "Logging in to Docker registry ${REGISTRY}..."
        echo "${REGISTRY_PASSWORD}" | docker login "${REGISTRY}" \
            -u "${REGISTRY_USERNAME}" --password-stdin
        print_info "Registry login succeeded."
    else
        print_warn "REGISTRY is set but REGISTRY_USERNAME/REGISTRY_PASSWORD are not."
        print_info "If you already logged in manually (docker login), push may still work."
    fi
}

build_image() {
    local target="$1"
    local name dockerfile
    if [ "$target" = "server" ]; then
        name="${SERVER_IMAGE_NAME}"
        dockerfile="deploy/Dockerfile.server"
    else
        name="${WEB_IMAGE_NAME}"
        dockerfile="deploy/Dockerfile.web"
    fi
    local image
    image="$(full_image "$name")"

    print_step "Building ${target} image: ${image}"
    print_info "Dockerfile: ${dockerfile}"
    print_info "Context: ${PROJECT_DIR} (multi-stage build: Maven/npm run inside Docker)"

    docker build -f "${PROJECT_DIR}/${dockerfile}" -t "${image}" "${PROJECT_DIR}"
    print_info "${target} image built: ${image}"
}

push_image() {
    local target="$1"
    local name
    if [ "$target" = "server" ]; then
        name="${SERVER_IMAGE_NAME}"
    else
        name="${WEB_IMAGE_NAME}"
    fi
    local image
    image="$(full_image "$name")"

    print_step "Pushing ${image}..."
    docker push "${image}"
    print_info "Pushed: ${image}"
}

build_target() {
    local target="$1"
    print_info "========================================="
    print_info "Building DockYard ${target} image (tag: ${IMAGE_TAG})"
    print_info "========================================="

    check_requirements
    load_env
    build_image "$target"

    if [ "${DO_PUSH}" = "1" ]; then
        login_registry
        push_image "$target"
    fi
}

show_help() {
    echo "DockYard image build script (multi-stage: Maven/npm run inside Docker)"
    echo ""
    echo "Usage: $0 [all|server|web] [--tag <version>] [--push] [--no-push]"
    echo ""
    echo "Targets:"
    echo "  all      build server + web (default)"
    echo "  server   build dockyard-server image only"
    echo "  web      build dockyard-web image only"
    echo ""
    echo "Options:"
    echo "  --tag <version>   image tag (default: latest)"
    echo "  --push            push after build"
    echo "  --no-push         build only, never push"
    echo ""
    echo "Push policy:"
    echo "  By default pushing happens when REGISTRY is configured in deploy/.env"
    echo "  (with REGISTRY_USERNAME / REGISTRY_PASSWORD). Without REGISTRY only"
    echo "  local tags dockyard-server:<tag> / dockyard-web:<tag> are created,"
    echo "  which docker-compose.yml picks up as-is (source-build deploy mode)."
    echo ""
    echo "Examples:"
    echo "  $0                                  # server + web, tag latest"
    echo "  $0 server                           # server only"
    echo "  $0 all --tag v1.0.0 --push          # build both and push"
    echo "  $0 web --no-push                    # web only, never push"
}

# ==================== main / 主流程 ====================
main() {
    local target="all"
    IMAGE_TAG="latest"
    # empty = auto: push when REGISTRY is configured / 留空 = 自动：配置了 REGISTRY 才推送
    DO_PUSH=""

    while [ $# -gt 0 ]; do
        case "$1" in
            all|server|web)
                target="$1"
                shift
                ;;
            --tag)
                if [ -n "${2:-}" ]; then
                    IMAGE_TAG="$2"
                    shift 2
                else
                    print_error "--tag requires a value (e.g. v1.0.0)"
                    exit 1
                fi
                ;;
            --push)
                DO_PUSH="1"
                shift
                ;;
            --no-push)
                DO_PUSH="0"
                shift
                ;;
            help|--help|-h)
                show_help
                exit 0
                ;;
            *)
                print_error "Unknown argument: $1"
                echo ""
                show_help
                exit 1
                ;;
        esac
    done

    # Auto-decide push behavior from REGISTRY when not forced by flags
    # 未被 --push / --no-push 强制指定时，根据 REGISTRY 自动决定是否推送
    if [ -z "$DO_PUSH" ]; then
        load_env
        if [ -n "$REGISTRY" ]; then
            DO_PUSH="1"
        else
            DO_PUSH="0"
        fi
    fi

    case "$target" in
        all)
            build_target server
            build_target web
            ;;
        server)
            build_target server
            ;;
        web)
            build_target web
            ;;
    esac

    print_info "========================================="
    print_info "Done."
    if [ "$DO_PUSH" = "1" ]; then
        print_info "Deploy on the server:  cd deploy && ./deploy.sh update --tag ${IMAGE_TAG}"
    else
        print_info "Deploy locally:        cd deploy && ./deploy.sh update"
    fi
    print_info "========================================="
}

main "$@"
