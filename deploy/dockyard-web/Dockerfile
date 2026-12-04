# ================================================================================================================
# DockYard web 控制台（build context = 仓库根目录）
#   docker build -f deploy/dockyard-web/Dockerfile .
# Node 22：@babel/core 8.x 要求 node ^22.18.0 || >=24.11.0
# ================================================================================================================

# ---- 构建阶段 ----
FROM node:22-alpine AS build
WORKDIR /web

# 构建模式参数：production（默认）/ preview / development，对应 vite mode 与 npm scripts
ARG BUILD_MODE=production

# 调大 Node 堆内存，避免 Vite 构建期 OOM
ENV NODE_OPTIONS=--max-old-space-size=4096

COPY dockyard-web/package.json ./
RUN npm install --no-audit --no-fund

COPY dockyard-web/ ./
# 按模式选择构建脚本（见 dockyard-web/package.json 的 scripts）
RUN if [ "$BUILD_MODE" = "development" ]; then \
      npm run build:dev; \
    elif [ "$BUILD_MODE" = "preview" ]; then \
      npm run build:preview; \
    else \
      npm run build; \
    fi

# ---- 运行阶段：nginx（静态资源 + API 反代）----
FROM nginx:1.27-alpine

# 设置时区
ENV TZ=Asia/Shanghai

COPY deploy/dockyard-web/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist /usr/share/nginx/html

EXPOSE 80

# 健康检查（busybox wget，alpine 自带，探测站点根路径）
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD wget -qO- http://127.0.0.1/ >/dev/null || exit 1
