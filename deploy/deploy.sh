#!/usr/bin/env bash

# DockYard server-side deploy & operations script.
# DockYard 服务器端部署与运维脚本。
#
# Two modes, decided by REGISTRY in deploy/.env:
#   - REGISTRY unset -> source mode: `docker compose up -d --build`
#     (multi-stage Dockerfiles; no JDK/Node/Maven needed on the host)
#   - REGISTRY set   -> image mode:  `docker pull` + `docker compose up -d --no-build`
# 两种模式，由 deploy/.env 中的 REGISTRY 决定：
#   - 未配置 REGISTRY -> 源码模式：`docker compose up -d --build`
#     （多阶段 Dockerfile；宿主机无需 JDK/Node/Maven）
#   - 已配置 REGISTRY -> 镜像模式：`docker pull` + `docker compose up -d --no-build`
#
# Usage: ./deploy.sh [up|update|down|restart|logs|status] [server|web] [--env prod|test]
# Note: must be executed with bash, not sh.
# 注意：必须用 bash 执行，不支持 sh。
#
# Examples:
#   ./deploy.sh update                # deploy / upgrade (per mode above)
#   ./deploy.sh update --env test     # load .env.test overlay
#   ./deploy.sh update --tag v1.0.0   # image mode: pull a specific tag
#   ./deploy.sh status
#   ./deploy.sh logs server
#
# First-time setup (see docs/deployment.md):
#   1. Run dockyard-server/sql/init.sql once against your MySQL 8.
#   2. Create deploy/.env (+ optional overlay) and fill in every secret - see deploy/README.md.
# 首次部署（详见 docs/deployment.md）：
#   1. 对你的 MySQL 8 执行一次 dockyard-server/sql/init.sql。
#   2. 创建 deploy/.env（可选叠加覆盖文件）并填齐全部机密——见 deploy/README.md。

set -e
set -o pipefail
set -u

error_handler() {
    local line_number="$1"
    local exit_code="${2:-1}"
    print_error "========================================="
    print_error "Script failed!"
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
# ================================================

REGISTRY=""
IMAGE_TAG="latest"
ENVIRONMENT=""
COMMAND=""
SERVICE=""
COMPOSE_FILES=(--env-file "${SCRIPT_DIR}/.env")

# Load .env (+ per-env overlay): the overlay keys override the base values.
# Also computes SERVER_IMAGE / WEB_IMAGE for the image mode.
# 加载 .env（+ 环境覆盖文件）：覆盖键优先于基础值；同时为镜像模式计算
# SERVER_IMAGE / WEB_IMAGE。
load_env() {
    if [ -f "${SCRIPT_DIR}/.env" ]; then
        set -a
        source "${SCRIPT_DIR}/.env"
        set +a
    fi
    if [ -n "$ENVIRONMENT" ] && [ -f "${SCRIPT_DIR}/.env.${ENVIRONMENT}" ]; then
        set -a
        source "${SCRIPT_DIR}/.env.${ENVIRONMENT}"
        set +a
        print_info "Loaded overlay: .env.${ENVIRONMENT}"
    fi
    COMPOSE_FILES=(--env-file "${SCRIPT_DIR}/.env")
    if [ -n "$ENVIRONMENT" ] && [ -f "${SCRIPT_DIR}/.env.${ENVIRONMENT}" ]; then
        COMPOSE_FILES+=(--env-file "${SCRIPT_DIR}/.env.${ENVIRONMENT}")
    fi

    REGISTRY="${REGISTRY:-}"
    REGISTRY="${REGISTRY%/}"    # tolerate a trailing slash / 容忍末尾多余的斜杠
    IMAGE_TAG="${IMAGE_TAG:-latest}"

    if [ -n "$REGISTRY" ]; then
        export SERVER_IMAGE="${REGISTRY}/dockyard-server:${IMAGE_TAG}"
        export WEB_IMAGE="${REGISTRY}/dockyard-web:${IMAGE_TAG}"
        print_info "Image mode: ${SERVER_IMAGE} / ${WEB_IMAGE}"
    else
        print_info "Source mode: compose builds images locally (dockyard-server:latest / dockyard-web:latest)"
    fi
}

check_requirements() {
    print_step "Checking required tools..."
    if ! command -v docker &> /dev/null; then
        print_error "Docker is not installed. Please install Docker first."
        exit 1
    fi
    if ! docker compose version &> /dev/null 2>&1; then
        print_error "Docker Compose is not installed (docker compose v2 plugin required)."
        exit 1
    fi
    print_info "Docker version: $(docker --version)"
}

# Pre-flight: host paths used by the compose bind mounts. Pipeline steps run
# docker run -v / compose inside the server container, so these paths are
# resolved by the HOST dockerd and must exist on the host.
# 前置检查：compose bind mount 使用的宿主机路径。流水线步骤在 server 容器内
# 执行 docker run -v / compose，这些路径由宿主机 dockerd 解析，必须真实存在。
precheck() {
    print_step "Pre-flight checks..."

    if [ ! -S /var/run/docker.sock ]; then
        print_warn "/var/run/docker.sock not found - pipeline steps (git_checkout/docker_build/compose_deploy) will fail until it is available."
    fi

    local dirs=(
        "${HOST_DEPLOY_ROOT:-/home/dockyard}"
        "${HOST_BUILD_WORKSPACE:-/opt/build-workspace}"
        "${HOST_MAVEN_CACHE:-/root/.m2}"
        "${HOST_LOG_PATH:-./logs}/server"
    )
    for d in "${dirs[@]}"; do
        if mkdir -p "$d" 2>/dev/null; then
            print_info "Host path ready: $d"
        else
            print_warn "Cannot create $d (permission denied?) - create it manually or adjust HOST_* in .env"
        fi
    done

    print_info "Assuming the dockyard schema exists (dockyard-server/sql/init.sql; run it once if not)."
}

wait_healthy() {
    local port="${SERVER_PORT:-6703}"
    print_step "Waiting for server health (http://localhost:${port}/actuator/health)..."
    local i
    for i in $(seq 1 60); do
        if command -v curl &> /dev/null; then
            if curl -sf "http://localhost:${port}/actuator/health" 2>/dev/null | grep -q 'UP'; then
                print_info "Server is UP (after ~$((i * 2))s)."
                return 0
            fi
        else
            local st
            st=$(docker inspect --format '{{.State.Health.Status}}' dockyard-server 2>/dev/null || true)
            if [ "$st" = "healthy" ]; then
                print_info "Server container is healthy."
                return 0
            fi
        fi
        sleep 2
    done
    print_warn "Server health not confirmed within 120s - check: docker compose logs server"
}

show_urls() {
    echo ""
    print_info "========================================="
    print_info "Console:  http://localhost:${WEB_PORT:-8080}"
    print_info "API:      http://localhost:${SERVER_PORT:-6703}/actuator/health"
    print_info "========================================="
}

do_update() {
    precheck

    if [ -n "$REGISTRY" ]; then
        print_step "Image mode: pulling pre-built images..."
        if [ -z "$SERVICE" ] || [ "$SERVICE" = "server" ]; then
            docker pull "$SERVER_IMAGE"
        fi
        if [ -z "$SERVICE" ] || [ "$SERVICE" = "web" ]; then
            docker pull "$WEB_IMAGE"
        fi
        print_step "Starting with pre-built images (--no-build)..."
        docker compose "${COMPOSE_FILES[@]}" up -d --no-build ${SERVICE:+"$SERVICE"}
    else
        print_step "Source mode: building and starting (multi-stage, no JDK/Node needed)..."
        docker compose "${COMPOSE_FILES[@]}" up -d --build ${SERVICE:+"$SERVICE"}
    fi

    wait_healthy
    show_urls
}

do_up() {
    precheck
    print_step "Starting services (existing images are reused; missing ones are built)..."
    docker compose "${COMPOSE_FILES[@]}" up -d ${SERVICE:+"$SERVICE"}
    wait_healthy
    show_urls
}

do_down() {
    print_step "Stopping and removing containers..."
    docker compose "${COMPOSE_FILES[@]}" down
    print_info "Stack stopped (named volume dockyard-cred-key is preserved)."
}

do_restart() {
    print_step "Restarting..."
    docker compose "${COMPOSE_FILES[@]}" restart ${SERVICE:+"$SERVICE"}
    print_info "Restarted."
}

do_logs() {
    docker compose "${COMPOSE_FILES[@]}" logs -f --tail=100 ${SERVICE:+"$SERVICE"}
}

do_status() {
    print_info "Service status:"
    docker compose "${COMPOSE_FILES[@]}" ps
    show_urls
}

show_help() {
    echo "DockYard server-side deploy & operations script"
    echo ""
    echo "Usage: $0 [up|update|down|restart|logs|status] [server|web] [--env prod|test] [--tag <version>]"
    echo ""
    echo "Commands:"
    echo "  update        deploy / upgrade (see modes below)"
    echo "  up            start without forcing a rebuild or pull"
    echo "  down          stop and remove containers (volumes preserved)"
    echo "  restart       restart server / web (or the given one)"
    echo "  logs          follow logs (optionally of server or web)"
    echo "  status        show container status and access URLs"
    echo ""
    echo "Options:"
    echo "  server|web    target a single service (optional)"
    echo "  --env <env>   load .env.<env> overlay on top of .env (default: DEPLOY_ENV in .env)"
    echo "  --tag <ver>   image mode only: pull the given tag (default: IMAGE_TAG in .env, latest)"
    echo ""
    echo "Modes (decided by REGISTRY in .env):"
    echo "  REGISTRY unset -> source mode:  compose up -d --build (multi-stage, no JDK/Node needed)"
    echo "  REGISTRY set   -> image mode:   docker pull + compose up -d --no-build"
    echo ""
    echo "First-time setup (see docs/deployment.md):"
    echo "  1. Run dockyard-server/sql/init.sql once against your MySQL 8."
    echo "  2. Create deploy/.env (+ optional overlay) and fill in every secret (see deploy/README.md)."
    echo ""
    echo "Examples:"
    echo "  $0 update                    # deploy / upgrade"
    echo "  $0 update --env test         # deploy with the test overlay"
    echo "  $0 update --tag v1.0.0       # image mode: pull tag v1.0.0"
    echo "  $0 logs server               # follow server logs"
    echo "  $0 status                    # show status"
}

# ==================== main / 主流程 ====================
main() {
    while [ $# -gt 0 ]; do
        case "$1" in
            up|update|down|restart|logs|status)
                COMMAND="$1"
                shift
                ;;
            server|web)
                SERVICE="$1"
                shift
                ;;
            --env)
                if [ -n "${2:-}" ]; then
                    ENVIRONMENT="$2"
                    shift 2
                else
                    print_error "--env requires a value (prod|test)"
                    exit 1
                fi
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

    if [ -z "$COMMAND" ]; then
        show_help
        exit 0
    fi

    # ENVIRONMENT defaults to DEPLOY_ENV from .env when --env is not given
    # 未传 --env 时，ENVIRONMENT 默认取 .env 中的 DEPLOY_ENV
    if [ -z "$ENVIRONMENT" ] && [ -f "${SCRIPT_DIR}/.env" ]; then
        ENVIRONMENT="$(grep -E '^DEPLOY_ENV=' "${SCRIPT_DIR}/.env" | tail -1 | cut -d= -f2 | tr -d '[:space:]')"
    fi

    load_env
    check_requirements

    case "$COMMAND" in
        up)      do_up ;;
        update)  do_update ;;
        down)    do_down ;;
        restart) do_restart ;;
        logs)    do_logs ;;
        status)  do_status ;;
    esac
}

main "$@"
