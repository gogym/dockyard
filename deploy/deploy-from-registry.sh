#!/usr/bin/env bash

# DockYard 从镜像仓库一键部署脚本
# 使用方式: ./deploy-from-registry.sh [命令] [服务名] [--tag <版本>]
# 示例:
#   ./deploy-from-registry.sh update                          # 交互式选择服务，使用 .env 中的 tag
#   ./deploy-from-registry.sh update dockyard-server          # 仅更新后端服务
#   ./deploy-from-registry.sh update dockyard-web --tag v1.0.0  # 更新前端，指定镜像版本 v1.0.0
#   ./deploy-from-registry.sh restart dockyard-server         # 仅重启后端服务
#   ./deploy-from-registry.sh logs dockyard-server            # 查看后端日志
#   ./deploy-from-registry.sh status                          # 查看所有服务状态
# 注意：此脚本必须使用 bash 执行，不支持 sh

# 严格模式：遇到错误立即退出
set -e
set -o pipefail
set -u

# 错误处理函数
error_handler() {
    local line_number="$1"
    local exit_code="${2:-1}"
    print_error "========================================="
    print_error "脚本执行失败！"
    print_error "错误行号: ${line_number}"
    print_error "错误代码: ${exit_code}"
    print_error "========================================="
    print_error "请检查上述错误信息并修复后重试"
    exit ${exit_code}
}

# 捕获错误
trap 'error_handler ${LINENO} $?' ERR

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

print_info()  { echo -e "${GREEN}[INFO]${NC} $1"; }
print_warn()  { echo -e "${YELLOW}[WARN]${NC} $1"; }
print_error() { echo -e "${RED}[ERROR]${NC} $1"; }
print_step()  { echo -e "${BLUE}[STEP]${NC} $1"; }

# ==================== 配置区 ====================
# 脚本所在目录（即 deploy 目录）
SCRIPT_DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
DEPLOY_DIR="${SCRIPT_DIR}"

# Docker 镜像仓库配置
REGISTRY=${REGISTRY:-"ccr.ccs.tencentyun.com/sidu"}

# 所有可部署的服务列表（服务名与镜像名一致）
ALL_SERVICES=(
    "mysql"
    "dockyard-server"
    "dockyard-web"
)

# 全局 tag 变量（可通过 --tag 参数覆盖）
DEPLOY_TAG=""
# ================================================

# 加载 .env 文件（基础配置 + 环境特定配置叠加）
load_env() {
    # 1. 先加载基础配置
    if [ -f "${DEPLOY_DIR}/.env" ]; then
        set -a
        source "${DEPLOY_DIR}/.env"
        set +a
    fi

    # 2. 根据 DEPLOY_ENV 加载环境特定配置（覆盖基础值）
    if [ -n "${DEPLOY_ENV:-}" ]; then
        local env_file="${DEPLOY_DIR}/.env.${DEPLOY_ENV}"
        if [ -f "${env_file}" ]; then
            set -a
            source "${env_file}"
            set +a
            print_info "已加载环境配置: .env.${DEPLOY_ENV}"
        else
            print_warn "环境配置文件不存在: ${env_file}"
        fi
    fi

    # 3. CLI 参数覆盖（优先级最高）：指定 tag 时覆盖所有镜像标签变量
    if [ -n "${DEPLOY_TAG}" ]; then
        export SERVER_IMAGE_TAG="${DEPLOY_TAG}"
        export WEB_IMAGE_TAG="${DEPLOY_TAG}"
        print_info "使用镜像版本: ${DEPLOY_TAG}"
    fi

    REGISTRY="${REGISTRY:-ccr.ccs.tencentyun.com/sidu}"
    REGISTRY="${REGISTRY%/}"    # 容忍末尾多余的斜杠
}

# 检查必要工具
check_requirements() {
    print_step "检查必要工具..."

    # 检查 Docker（支持 sudo）
    if ! command -v docker &> /dev/null; then
        if command -v sudo &> /dev/null && sudo docker --version &> /dev/null; then
            print_warn "Docker 需要 sudo 权限，建议使用 sudo usermod -aG docker $USER 添加权限"
            DOCKER_CMD="sudo docker"
        else
            print_error "Docker 未安装，请先安装 Docker"
            exit 1
        fi
    else
        DOCKER_CMD="docker"
    fi

    # 检查 Docker Compose（v2 插件优先，回退 docker-compose）
    if ! command -v docker-compose &> /dev/null; then
        if ! docker compose version &> /dev/null 2>&1; then
            if command -v sudo &> /dev/null && sudo docker compose version &> /dev/null 2>&1; then
                DOCKER_COMPOSE_CMD="sudo docker compose"
            else
                print_error "Docker Compose 未安装，请先安装 Docker Compose"
                exit 1
            fi
        else
            DOCKER_COMPOSE_CMD="docker compose"
        fi
    else
        DOCKER_COMPOSE_CMD="docker-compose"
    fi

    print_info "所有必要工具已就绪"
    print_info "Docker 命令: ${DOCKER_CMD}"
    print_info "Docker Compose 命令: ${DOCKER_COMPOSE_CMD}"
}

# 前置检查：compose bind mount 使用的宿主机路径。流水线步骤在 server 容器内
# 执行 docker run -v / compose，这些路径由宿主机 dockerd 解析，必须真实存在。
precheck() {
    print_step "前置检查（宿主机 bind 路径）..."

    if [ ! -S /var/run/docker.sock ]; then
        print_warn "/var/run/docker.sock 不存在——流水线步骤（git_checkout/docker_build/compose_deploy）在它可用前会失败。"
    fi

    local dirs=(
        "${HOST_DEPLOY_ROOT:-/home/dockyard}"
        "${HOST_BUILD_WORKSPACE:-/opt/build-workspace}"
        "${HOST_MAVEN_CACHE:-/root/.m2}"
        "${HOST_LOG_PATH:-./logs}/server"
    )
    for d in "${dirs[@]}"; do
        if mkdir -p "$d" 2>/dev/null; then
            print_info "宿主机路径就绪: $d"
        else
            print_warn "无法创建 $d（权限不足？）——请手动创建或调整 .env 中的 HOST_*"
        fi
    done

    print_info "假定 dockyard 库已存在（dockyard-server/sql/init.sql；若未创建请先执行一次）。"
}

# 登录 Docker 镜像仓库
login_registry() {
    print_step "登录 Docker 镜像仓库..."

    load_env

    if [ -n "${REGISTRY_USERNAME:-}" ] && [ -n "${REGISTRY_PASSWORD:-}" ]; then
        print_info "使用配置的凭据登录镜像仓库..."
        echo "${REGISTRY_PASSWORD}" | ${DOCKER_CMD} login ${REGISTRY} \
            -u "${REGISTRY_USERNAME}" --password-stdin

        if [ $? -eq 0 ]; then
            print_info "镜像仓库登录成功"
        else
            print_error "镜像仓库登录失败"
            exit 1
        fi
    else
        print_info "未配置镜像仓库凭据，尝试匿名访问..."
    fi
}

# 拉取指定服务的镜像（服务名与镜像名一致；mysql 为公共镜像无需拉取）
pull_service_image() {
    local service="$1"
    load_env

    case "$service" in
        mysql)
            print_info "mysql 使用公共镜像 mysql:8.0，跳过拉取"
            return
            ;;
    esac

    local tag="${DEPLOY_TAG:-latest}"
    case "$service" in
        dockyard-server) tag="${DEPLOY_TAG:-${SERVER_IMAGE_TAG:-latest}}" ;;
        dockyard-web)    tag="${DEPLOY_TAG:-${WEB_IMAGE_TAG:-latest}}" ;;
    esac

    local image="${REGISTRY}/${service}:${tag}"
    print_info "拉取镜像: ${image}"
    ${DOCKER_CMD} pull ${image}
    print_info "${service} 镜像拉取成功"
}

# 等待后端健康
wait_healthy() {
    local port="${DOCKYARD_SERVER_PORT:-6703}"
    print_step "等待后端健康（http://localhost:${port}/actuator/health）..."
    local i
    for i in $(seq 1 60); do
        if command -v curl &> /dev/null; then
            if curl -sf "http://localhost:${port}/actuator/health" 2>/dev/null | grep -q 'UP'; then
                print_info "后端已 UP（约 $((i * 2))s）。"
                return 0
            fi
        else
            local st
            st=$(${DOCKER_CMD} inspect --format '{{.State.Health.Status}}' dockyard-server 2>/dev/null || true)
            if [ "$st" = "healthy" ]; then
                print_info "后端容器已 healthy。"
                return 0
            fi
        fi
        sleep 2
    done
    print_warn "120s 内未确认后端健康——请检查: ${DOCKER_COMPOSE_CMD} logs dockyard-server"
}

# 交互式选择要部署的服务
select_services() {
    echo ""
    echo -e "${BLUE}=========================================${NC}"
    echo -e "${BLUE}  请选择需要部署的服务${NC}"
    echo -e "${BLUE}=========================================${NC}"
    echo ""

    local i=1
    for s in "${ALL_SERVICES[@]}"; do
        printf "  %2d) %s\n" $i "$s"
        ((i++))
    done

    echo ""
    echo -e "  ${GREEN}a${NC}) 全部服务"
    echo -e "  ${YELLOW}q${NC}) 取消"
    echo ""

    read -p "请输入服务编号（多选用逗号分隔，如 1,2,3）: " selection

    if [ -z "$selection" ] || [ "$selection" = "q" ] || [ "$selection" = "Q" ]; then
        print_warn "已取消"
        exit 0
    fi

    if [ "$selection" = "a" ] || [ "$selection" = "A" ]; then
        echo "${ALL_SERVICES[@]}"
        return
    fi

    # 解析逗号分隔的编号
    local selected=()
    IFS=',' read -ra nums <<< "$selection"
    for num in "${nums[@]}"; do
        num=$(echo "$num" | xargs)  # 去除空格
        if [[ "$num" =~ ^[0-9]+$ ]] && [ "$num" -ge 1 ] && [ "$num" -le ${#ALL_SERVICES[@]} ]; then
            selected+=("${ALL_SERVICES[$((num-1))]}")
        else
            print_error "无效编号: $num"
            exit 1
        fi
    done

    if [ ${#selected[@]} -eq 0 ]; then
        print_warn "未选择任何服务"
        exit 0
    fi

    echo "${selected[@]}"
}

# 更新并重新部署（支持指定服务或全部）
update_and_deploy() {
    local service="${1:-}"

    # 如果未指定服务名，进入交互式选择
    if [ -z "$service" ]; then
        local selected_services
        selected_services=$(select_services)

        print_info "========================================="
        print_info "将部署以下服务:"
        for s in ${selected_services}; do
            print_info "  - ${s}"
        done
        print_info "========================================="
    else
        local selected_services="$service"
        print_info "========================================="
        print_info "开始更新服务: ${service}"
        print_info "========================================="
    fi

    # 1. 检查必要工具
    check_requirements

    # 2. 前置检查宿主机 bind 路径
    precheck

    # 3. 登录镜像仓库
    login_registry

    cd ${DEPLOY_DIR}
    load_env

    # 逐个更新选中的服务
    for svc in ${selected_services}; do
        print_step "更新服务: ${svc}"
        ${DOCKER_COMPOSE_CMD} stop ${svc} 2>/dev/null || true
        ${DOCKER_COMPOSE_CMD} rm -f ${svc} 2>/dev/null || true

        print_step "拉取新镜像: ${svc}"
        pull_service_image ${svc}

        print_step "启动服务: ${svc}"
        ${DOCKER_COMPOSE_CMD} up -d ${svc}
    done

    print_info "等待服务初始化..."
    sleep 10
    wait_healthy
    show_status
}

# 启动服务
start_services() {
    local service="${1:-}"

    print_step "启动服务..."
    cd ${DEPLOY_DIR}
    load_env

    if [ -n "$service" ]; then
        ${DOCKER_COMPOSE_CMD} up -d ${service}
        print_info "${service} 已启动"
    else
        ${DOCKER_COMPOSE_CMD} up -d
        print_info "所有服务已启动"
    fi

    sleep 5
    show_status
}

# 停止服务
stop_services() {
    local service="${1:-}"

    print_step "停止服务..."
    cd ${DEPLOY_DIR}
    load_env

    if [ -n "$service" ]; then
        ${DOCKER_COMPOSE_CMD} stop ${service}
        print_info "${service} 已停止"
    else
        ${DOCKER_COMPOSE_CMD} stop
        print_info "所有服务已停止"
    fi
}

# 重启服务
restart_services() {
    local service="${1:-}"

    print_step "重启服务..."
    cd ${DEPLOY_DIR}
    load_env

    if [ -n "$service" ]; then
        ${DOCKER_COMPOSE_CMD} restart ${service}
        print_info "${service} 已重启"
    else
        ${DOCKER_COMPOSE_CMD} restart
        print_info "所有服务已重启"
    fi
}

# 查看日志
show_logs() {
    cd ${DEPLOY_DIR}
    load_env

    if [ -n "${1:-}" ]; then
        print_info "查看 ${1} 日志..."
        ${DOCKER_COMPOSE_CMD} logs -f --tail=100 "$1"
    else
        print_info "查看所有服务日志..."
        ${DOCKER_COMPOSE_CMD} logs -f --tail=100
    fi
}

# 查看状态
show_status() {
    print_info "服务状态:"

    cd ${DEPLOY_DIR}
    load_env

    ${DOCKER_COMPOSE_CMD} ps

    echo ""
    print_info "========================================="
    print_info "服务端口:"
    print_info "  控制台(dockyard-web):  ${DOCKYARD_WEB_PORT:-80}  (http://<IP>:${DOCKYARD_WEB_PORT:-80})"
    print_info "  后端(dockyard-server): ${DOCKYARD_SERVER_PORT:-6703}  (http://<IP>:${DOCKYARD_SERVER_PORT:-6703}/actuator/health)"
    print_info "========================================="
}

# 显示帮助
show_help() {
    echo "DockYard 从镜像仓库一键部署脚本"
    echo ""
    echo "使用方式: $0 [命令] [服务名] [--tag <版本>]"
    echo ""
    echo "可用命令:"
    echo "  update [服务名]   - 拉取最新镜像并部署（不指定服务名则交互式选择）"
    echo "  start [服务名]    - 启动服务"
    echo "  stop [服务名]     - 停止服务"
    echo "  restart [服务名]  - 重启服务"
    echo "  logs [服务名]     - 查看日志"
    echo "  status            - 查看服务状态"
    echo "  help              - 显示此帮助信息"
    echo ""
    echo "可选参数:"
    echo "  --tag <版本>      - 指定镜像版本标签（如 v1.0.0），默认使用 .env 中的配置"
    echo ""
    echo "可用服务:"
    for s in "${ALL_SERVICES[@]}"; do
        echo "  ${s}"
    done
    echo ""
    echo "示例:"
    echo "  $0 update                                        # 交互式选择服务"
    echo "  $0 update dockyard-server                        # 仅更新后端服务"
    echo "  $0 update dockyard-web --tag v1.0.0              # 更新前端，指定版本 v1.0.0"
    echo "  $0 restart dockyard-server                       # 仅重启后端服务"
    echo "  $0 logs dockyard-server                          # 查看后端日志"
    echo "  $0 status                                        # 查看所有服务状态"
    echo ""
    echo "注意事项:"
    echo "  1. 确保已安装: docker, docker-compose"
    echo "  2. 如果镜像仓库需要认证，请在 .env 中配置 REGISTRY_USERNAME 和 REGISTRY_PASSWORD"
    echo "  3. 将整个 deploy 目录上传到服务器后执行此脚本"
    echo "  4. 在 .env 中设置 DEPLOY_ENV=prod 或 DEPLOY_ENV=test 切换环境配置"
    echo "     会自动加载 .env.prod 或 .env.test 覆盖基础配置"
    echo ""
}

# 解析参数（提取 --tag 参数）
parse_args() {
    local args=()
    DEPLOY_TAG=""
    while [ $# -gt 0 ]; do
        case "$1" in
            --tag)
                if [ -n "${2:-}" ]; then
                    DEPLOY_TAG="$2"
                    shift 2
                else
                    print_error "--tag 需要指定版本标签（如 v1.0.0）"
                    exit 1
                fi
                ;;
            *)
                args+=("$1")
                shift
                ;;
        esac
    done
    # 将剩余参数放回
    PARSED_ARGS=("${args[@]+"${args[@]}"}")
}

# 主函数
main() {
    parse_args "$@"

    local command="${PARSED_ARGS[0]:-help}"
    local service="${PARSED_ARGS[1]:-}"

    case "$command" in
        update)
            update_and_deploy "$service"
            ;;
        start)
            check_requirements
            start_services "$service"
            ;;
        stop)
            stop_services "$service"
            ;;
        restart)
            restart_services "$service"
            ;;
        logs)
            show_logs "$service"
            ;;
        status)
            check_requirements
            show_status
            ;;
        help|--help|-h)
            show_help
            ;;
        *)
            print_error "未知命令: $command"
            show_help
            exit 1
            ;;
    esac
}

main "$@"
