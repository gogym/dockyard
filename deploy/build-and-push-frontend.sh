#!/usr/bin/env bash

# ============================================
# DockYard 前端（dockyard-web）构建 & Docker镜像推送脚本
# 使用方式: ./build-and-push-frontend.sh [命令] [--mode <环境>] [--tag <版本>]
# 示例:
#   ./build-and-push-frontend.sh                    # 构建并推送 latest（production）
#   ./build-and-push-frontend.sh --mode preview     # preview 模式构建并推送
#   ./build-and-push-frontend.sh --mode development # development 模式构建并推送
#   ./build-and-push-frontend.sh --tag v1.0.0       # 构建并推送 v1.0.0
#   ./build-and-push-frontend.sh build --mode preview --tag v1.0.0-rc1  # 仅构建
#   ./build-and-push-frontend.sh push --tag v1.0.0  # 仅推送
# 注意：此脚本必须使用 bash 执行，不支持 sh
# ============================================

set -e
set -o pipefail
set -u

# 错误处理
error_handler() {
    local line_number="$1"
    local exit_code="${2:-1}"
    print_error "========================================="
    print_error "构建失败！"
    print_error "错误行号: ${line_number}"
    print_error "错误代码: ${exit_code}"
    print_error "========================================="
    print_error "请检查上述错误信息并修复后重试"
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

# Docker 镜像配置（镜像名与服务名一致，便于 compose 拉取）
REGISTRY="ccr.ccs.tencentyun.com/sidu"
IMAGE_NAME="dockyard-web"
IMAGE_TAG="latest"

# 构建模式：production（默认）/ preview / development，对应 vite mode（见 dockyard-web/package.json）
BUILD_MODE="production"

# 前端项目目录（本仓库内）
FRONTEND_PROJECT_DIR="${PROJECT_DIR}/dockyard-web"
# Dockerfile 与 nginx.conf 统一放在 deploy 下（build context = 仓库根）
DOCKERFILE_PATH="${PROJECT_DIR}/deploy/dockyard-web/Dockerfile"
# ================================================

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
    REGISTRY="${REGISTRY:-ccr.ccs.tencentyun.com/sidu}"
    REGISTRY="${REGISTRY%/}"    # 容忍末尾多余的斜杠
}

# 检查必要工具与文件
check_requirements() {
    print_step "检查必要工具..."

    if ! command -v docker &> /dev/null; then
        print_error "Docker 未安装，请先安装 Docker"
        exit 1
    fi

    if [ ! -f "${FRONTEND_PROJECT_DIR}/package.json" ]; then
        print_error "前端项目 package.json 不存在: ${FRONTEND_PROJECT_DIR}/package.json"
        exit 1
    fi

    if [ ! -f "${DOCKERFILE_PATH}" ]; then
        print_error "Dockerfile 不存在: ${DOCKERFILE_PATH}"
        exit 1
    fi

    print_info "所有必要工具已就绪"
    print_info "Docker 版本: $(docker --version)"
    print_info "前端项目目录: ${FRONTEND_PROJECT_DIR}"
    print_info "构建模式: ${BUILD_MODE}"
    print_info "镜像标签: ${IMAGE_TAG}"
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

# 构建前端 Docker 镜像
build_image() {
    print_step "构建前端 Docker 镜像..."

    local full_image="${REGISTRY}/${IMAGE_NAME}:${IMAGE_TAG}"
    print_info "构建 Docker 镜像: ${full_image}"
    print_info "构建模式: ${BUILD_MODE}"
    print_info "项目目录: ${FRONTEND_PROJECT_DIR}"
    print_info "Dockerfile: ${DOCKERFILE_PATH}"

    # Dockerfile 与 nginx.conf 位于 deploy/dockyard-web/，以仓库根作为 build context
    cd ${PROJECT_DIR}
    docker build --build-arg "BUILD_MODE=${BUILD_MODE}" -f "${DOCKERFILE_PATH}" -t "${full_image}" .

    print_info "前端镜像构建成功: ${full_image}"
}

# 推送镜像到仓库
push_image() {
    print_step "推送镜像到仓库..."

    local full_image="${REGISTRY}/${IMAGE_NAME}:${IMAGE_TAG}"

    print_info "推送前端镜像: ${full_image}"
    docker push ${full_image}

    if [ $? -eq 0 ]; then
        print_info "前端镜像推送成功"
    else
        print_error "前端镜像推送失败"
        exit 1
    fi
}

# 构建并推送前端镜像
build_and_push() {
    print_info "========================================="
    print_info "开始构建并推送前端镜像"
    print_info "构建模式: ${BUILD_MODE}"
    print_info "镜像标签: ${IMAGE_TAG}"
    print_info "========================================="

    check_requirements
    login_registry
    build_image
    push_image

    print_info "========================================="
    print_info "构建并推送完成！"
    print_info "========================================="
    print_info "前端镜像: ${REGISTRY}/${IMAGE_NAME}:${IMAGE_TAG}"
    print_info ""
    print_info "使用以下命令部署:"
    print_info "  cd deploy"
    print_info "  ./deploy-from-registry.sh update dockyard-web --tag ${IMAGE_TAG}"
    print_info "========================================="
}

# 解析参数
parse_args() {
    local args=()
    IMAGE_TAG="latest"
    BUILD_MODE="production"

    while [ $# -gt 0 ]; do
        case "$1" in
            --mode)
                if [ -n "${2:-}" ]; then
                    BUILD_MODE="$2"
                    shift 2
                else
                    print_error "--mode 需要指定构建模式（production | preview | development）"
                    exit 1
                fi
                ;;
            --tag)
                if [ -n "${2:-}" ]; then
                    IMAGE_TAG="$2"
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
    PARSED_ARGS=("${args[@]+"${args[@]}"}")

    case "${BUILD_MODE}" in
        production|preview|development) ;;
        *)
            print_error "无效的构建模式: ${BUILD_MODE}（期望 production | preview | development）"
            exit 1
            ;;
    esac
}

# 显示帮助
show_help() {
    echo "DockYard 前端（dockyard-web）镜像构建并推送脚本"
    echo ""
    echo "使用方式: $0 [命令] [--mode <环境>] [--tag <版本>]"
    echo ""
    echo "可用命令:"
    echo "  all          - 构建并推送前端镜像（默认）"
    echo "  build        - 仅构建前端镜像（不推送）"
    echo "  push         - 仅推送已构建的镜像"
    echo "  help         - 显示此帮助信息"
    echo ""
    echo "可选参数:"
    echo "  --mode <环境>    - 构建模式：production（默认）/ preview / development"
    echo "                     对应 Dockerfile BUILD_MODE 与 vite mode（见 dockyard-web/package.json）"
    echo "  --tag <版本>     - 镜像版本标签，默认 latest"
    echo ""
    echo "示例:"
    echo "  $0                                       # 生产 latest 版本"
    echo "  $0 --mode preview                        # preview 模式"
    echo "  $0 --mode development                    # development 模式"
    echo "  $0 --tag v1.0.0                          # v1.0.0 版本"
    echo "  $0 build --mode preview --tag v1.0.0-rc1 # 仅构建"
    echo "  $0 push --tag v1.0.0                     # 仅推送"
    echo ""
    echo "前端项目路径:"
    echo "  ${FRONTEND_PROJECT_DIR}"
    echo ""
}

# 主函数
main() {
    parse_args "$@"

    local command="${PARSED_ARGS[0]:-all}"

    case "$command" in
        all)
            build_and_push
            ;;
        build)
            print_info "========================================="
            print_info "开始构建前端镜像"
            print_info "构建模式: ${BUILD_MODE}"
            print_info "镜像标签: ${IMAGE_TAG}"
            print_info "========================================="
            check_requirements
            load_env
            build_image
            print_info "前端镜像构建完成: ${REGISTRY}/${IMAGE_NAME}:${IMAGE_TAG}"
            ;;
        push)
            print_info "========================================="
            print_info "开始推送镜像"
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
