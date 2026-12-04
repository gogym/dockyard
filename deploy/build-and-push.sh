#!/usr/bin/env bash

# DockYard 后端镜像构建并推送脚本
# 使用方式: ./build-and-push.sh <服务名> [all|build|push|list|help] [镜像标签]
# 示例:
#   ./build-and-push.sh dockyard-server                    # 构建并推送 latest
#   ./build-and-push.sh dockyard-server all v1.0.0         # 构建并推送 v1.0.0
#   ./build-and-push.sh dockyard-server build latest       # 仅构建
#   ./build-and-push.sh dockyard-server push latest        # 仅推送
#   ./build-and-push.sh list                               # 列出可用服务
# 注意：此脚本必须使用 bash 执行，不支持 sh
#
# 说明：dockyard-server 的 Dockerfile 为多阶段构建，Maven 在镜像内执行，
#       本机无需安装 JDK/Maven（build context = 仓库根）。

# 严格模式
set -e
set -o pipefail
set -u

# 错误处理
error_handler() {
    local line_number="$1"
    local exit_code="${2:-1}"
    echo -e "\033[0;31m[ERROR]\033[0m 构建失败！"
    echo -e "\033[0;31m[ERROR]\033[0m 错误行号: ${line_number}"
    echo -e "\033[0;31m[ERROR]\033[0m 错误代码: ${exit_code}"
    exit ${exit_code}
}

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
# 脚本所在目录 / 项目根目录
SCRIPT_DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
PROJECT_DIR="$(dirname ${SCRIPT_DIR})"

# 所有可用服务列表
AVAILABLE_SERVICES=(
    "dockyard-server"
)

# Dockerfile 路径（相对于项目根，build context = 仓库根）
declare -A SERVICE_DOCKERFILE=(
    ["dockyard-server"]="deploy/dockyard-server/Dockerfile"
)

# Docker 镜像仓库（可被 .env 的 REGISTRY 覆盖）
REGISTRY="ccr.ccs.tencentyun.com/sidu"

# 服务名（通过参数指定）
SERVICE_NAME="${1:-}"

# 镜像标签（默认 latest）
IMAGE_TAG="${3:-latest}"
# ================================================

# 检查服务名是否有效
validate_service() {
    local service="$1"
    for s in "${AVAILABLE_SERVICES[@]}"; do
        if [ "$s" = "$service" ]; then
            return 0
        fi
    done
    return 1
}

# 列出所有可用服务
list_services() {
    echo "可用的服务列表："
    echo ""
    for s in "${AVAILABLE_SERVICES[@]}"; do
        local dockerfile="${PROJECT_DIR}/${SERVICE_DOCKERFILE[$s]}"
        if [ -f "$dockerfile" ]; then
            echo -e "  ${GREEN}✓${NC} ${s}"
        else
            echo -e "  ${RED}✗${NC} ${s} (Dockerfile 缺失)"
        fi
    done
    echo ""
    echo "使用方式: $0 <服务名> [all|build|push] [标签]"
}

# 检查必要工具
check_requirements() {
    print_step "检查必要工具..."

    if ! command -v docker &> /dev/null; then
        print_error "Docker 未安装，请先安装 Docker"
        exit 1
    fi

    print_info "所有必要工具已就绪"
    print_info "Docker 版本: $(docker --version)"
}

# 加载 .env 文件（+ DEPLOY_ENV 覆盖）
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
    export REGISTRY=${REGISTRY:-"ccr.ccs.tencentyun.com/sidu"}
    REGISTRY="${REGISTRY%/}"    # 容忍末尾多余的斜杠
}

# 登录 Docker 镜像仓库
login_registry() {
    print_step "登录 Docker 镜像仓库..."

    load_env

    if [ -n "${REGISTRY_USERNAME:-}" ] && [ -n "${REGISTRY_PASSWORD:-}" ]; then
        print_info "使用配置的凭据登录..."
        echo "${REGISTRY_PASSWORD}" | docker login ${REGISTRY} \
            -u "${REGISTRY_USERNAME}" --password-stdin

        if [ $? -eq 0 ]; then
            print_info "镜像仓库登录成功"
        else
            print_error "镜像仓库登录失败"
            exit 1
        fi
    else
        print_warn "未配置镜像仓库凭据"
        print_info "请在 .env 中配置 REGISTRY_USERNAME 和 REGISTRY_PASSWORD"
        print_info "或手动执行: docker login ${REGISTRY}"
        read -p "是否继续？(y/n) " -n 1 -r
        echo
        if [[ ! $REPLY =~ ^[Yy]$ ]]; then
            exit 1
        fi
    fi
}

# 构建 Docker 镜像（多阶段：Maven 在镜像内执行，本机无需 JDK/Maven）
build_image() {
    print_step "构建 ${SERVICE_NAME} Docker 镜像..."

    local dockerfile="${PROJECT_DIR}/${SERVICE_DOCKERFILE[$SERVICE_NAME]}"
    if [ ! -f "$dockerfile" ]; then
        print_error "Dockerfile 不存在: ${dockerfile}"
        exit 1
    fi

    local full_image="${REGISTRY}/${SERVICE_NAME}:${IMAGE_TAG}"
    print_info "构建 Docker 镜像: ${full_image}"
    print_info "Dockerfile: ${dockerfile}"
    print_info "Context: ${PROJECT_DIR}（多阶段构建，Maven 在镜像内执行）"

    # 使用项目根目录作为 build context
    cd ${PROJECT_DIR}
    docker build -f "${dockerfile}" -t "${full_image}" .

    print_info "${SERVICE_NAME} 镜像构建成功: ${full_image}"
}

# 推送镜像到仓库
push_image() {
    print_step "推送镜像到仓库..."

    local full_image="${REGISTRY}/${SERVICE_NAME}:${IMAGE_TAG}"

    print_info "推送镜像: ${full_image}"
    docker push ${full_image}

    if [ $? -eq 0 ]; then
        print_info "${SERVICE_NAME} 镜像推送成功"
    else
        print_error "${SERVICE_NAME} 镜像推送失败"
        exit 1
    fi
}

# 构建并推送
build_and_push() {
    print_info "========================================="
    print_info "开始构建并推送 ${SERVICE_NAME}"
    print_info "镜像标签: ${IMAGE_TAG}"
    print_info "========================================="

    check_requirements
    load_env
    login_registry
    build_image
    push_image

    print_info "========================================="
    print_info "构建并推送完成！"
    print_info "========================================="
    print_info "镜像: ${REGISTRY}/${SERVICE_NAME}:${IMAGE_TAG}"
    print_info ""
    print_info "使用以下命令部署:"
    print_info "  cd deploy"
    print_info "  ./deploy-from-registry.sh update ${SERVICE_NAME} --tag ${IMAGE_TAG}"
    print_info "========================================="
}

# 显示帮助
show_help() {
    echo "DockYard 后端镜像构建并推送脚本"
    echo ""
    echo "使用方式: $0 <服务名> [命令] [镜像标签]"
    echo ""
    echo "参数:"
    echo "  服务名   - 必填，指定要构建的服务（见下方列表）"
    echo ""
    echo "可用命令:"
    echo "  all       - 构建并推送镜像（默认）"
    echo "  build     - 仅构建镜像（不推送）"
    echo "  push      - 仅推送已构建的镜像"
    echo "  list      - 列出所有可用服务"
    echo "  help      - 显示此帮助信息"
    echo ""
    echo "镜像标签:"
    echo "  可选参数，默认为 latest"
    echo "  示例: $0 dockyard-server all v1.0.0"
    echo ""
    echo "可用服务:"
    for s in "${AVAILABLE_SERVICES[@]}"; do
        echo "  ${s}"
    done
    echo ""
    echo "示例:"
    echo "  $0 dockyard-server                    # 构建并推送 latest"
    echo "  $0 dockyard-server all v1.0.0         # 构建并推送 v1.0.0"
    echo "  $0 dockyard-server build latest       # 仅构建"
    echo "  $0 dockyard-server push latest        # 仅推送"
    echo "  $0 list                               # 列出所有服务"
    echo ""
    echo "配置:"
    echo "  请在 .env 文件中配置镜像仓库凭据："
    echo "  REGISTRY_USERNAME=your_username"
    echo "  REGISTRY_PASSWORD=your_password"
    echo ""
}

# 主函数
main() {
    local service="${1:-}"
    local command="${2:-all}"
    local tag="${3:-latest}"
    IMAGE_TAG=$tag

    # 处理无参数或 help
    if [ -z "$service" ] || [ "$service" = "help" ] || [ "$service" = "--help" ] || [ "$service" = "-h" ]; then
        show_help
        exit 0
    fi

    # 处理 list 命令
    if [ "$service" = "list" ]; then
        list_services
        exit 0
    fi

    # 验证服务名
    if ! validate_service "$service"; then
        print_error "未知服务: $service"
        echo ""
        list_services
        exit 1
    fi

    SERVICE_NAME="$service"

    case "$command" in
        all)
            build_and_push
            ;;
        build)
            print_info "========================================="
            print_info "开始构建 ${SERVICE_NAME} 镜像"
            print_info "镜像标签: ${IMAGE_TAG}"
            print_info "========================================="
            check_requirements
            load_env
            build_image
            print_info "${SERVICE_NAME} 镜像构建完成: ${REGISTRY}/${SERVICE_NAME}:${IMAGE_TAG}"
            ;;
        push)
            print_info "========================================="
            print_info "开始推送 ${SERVICE_NAME} 镜像"
            print_info "镜像标签: ${IMAGE_TAG}"
            print_info "========================================="
            check_requirements
            login_registry
            push_image
            print_info "镜像推送完成"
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
