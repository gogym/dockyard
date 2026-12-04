# ================================================================================================================
# DockYard server 镜像：从源码多阶段构建（build context = 仓库根目录）
#   docker build -f deploy/dockyard-server/Dockerfile .
#
# 平台本机执行的流水线步骤（git 拉取、docker build/push、compose 部署）在本容器内运行，
# 因此运行时镜像自带 git、docker CLI 与 compose 插件；docker daemon 经宿主机的
# /var/run/docker.sock 访问（运行时挂载）。
# ================================================================================================================

# ---- 构建阶段：Maven + JDK17 ----
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 先缓存依赖（仅源码变化时重跑很快）
COPY dockyard-server/pom.xml ./
RUN mvn -B -q dependency:go-offline || true

COPY dockyard-server/src ./src
RUN mvn -B -q package -DskipTests

# ---- 运行阶段：JRE17 ----
FROM eclipse-temurin:17-jre
WORKDIR /app

# 时区 + UTF-8 locale（否则 sun.jnu.encoding 退化为 ANSI_X3.4-1968，非 ASCII 命令输出会变乱码）
ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo "$TZ" > /etc/timezone \
    && apt-get update \
    && apt-get install -y --no-install-recommends git curl ca-certificates tar gzip locales \
    && rm -rf /var/lib/apt/lists/* \
    && localedef -i en_US -f UTF-8 en_US.UTF-8
ENV LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8

# 容器内流水线步骤所需的 docker CLI + compose 插件
ARG DOCKER_CLI_VERSION=27.3.1
ARG DOCKER_COMPOSE_VERSION=2.39.1
RUN curl -fsSL "https://download.docker.com/linux/static/stable/x86_64/docker-${DOCKER_CLI_VERSION}.tgz" -o /tmp/docker.tgz \
    && tar -xzf /tmp/docker.tgz -C /tmp \
    && mv /tmp/docker/docker /usr/local/bin/docker \
    && chmod +x /usr/local/bin/docker \
    && mkdir -p /usr/local/lib/docker/cli-plugins \
    && curl -fsSL "https://github.com/docker/compose/releases/download/v${DOCKER_COMPOSE_VERSION}/docker-compose-linux-x86_64" \
      -o /usr/local/lib/docker/cli-plugins/docker-compose \
    && chmod +x /usr/local/lib/docker/cli-plugins/docker-compose \
    && rm -rf /tmp/docker /tmp/docker.tgz \
    && git --version && docker --version && docker compose version
# 不装 buildx 插件：强制经典构建器（CLI 27 默认 BuildKit，缺插件会直接报错）
ENV DOCKER_BUILDKIT=0

COPY --from=build /build/target/dockyard-server-1.0.0.jar app.jar

# 机密只来自环境变量（prod profile）；见 deploy/README.md。凭据主密钥 dockyard.jenkins.cred-key 特意不设属性默认值。
ENV JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=200"
ENV JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"

EXPOSE 6703

HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:6703/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
