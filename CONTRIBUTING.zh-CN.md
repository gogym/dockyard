# 参与 DockYard 贡献

[English](CONTRIBUTING.md) | **简体中文**

感谢关注并参与贡献！本文档涵盖搭建开发环境的基础步骤与代码库遵循的规范。

## 开发环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17+ | server 构建与运行 |
| Maven（或 mvnd） | 3.9+ | `mvn` 通用；`mvnd` 更快 |
| Node.js | 22+ | 前端构建与测试（@babel/core 8.x 要求 ^22.18.0） |
| MySQL | 8.0+ | schema 见 `dockyard-server/sql/init.sql` |
| Docker | 24+ | 部署目标机与 compose 栈 |

## 快速上手

```bash
# 后端
cd dockyard-server
mvn test                     # 单元测试
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# 前端
cd dockyard-web
npm install
npm run dev                  # vite 开发服务器，/api 代理到 localhost:6703
npm run build && npx vitest run
```

dev profile（`application-dev.yml`）指向 `localhost` 并使用环境变量占位符。
在 shell 中填入变量，或直接运行 `deploy/` 下的 compose 栈。

## 代码规范

- **注释与标识符使用英文。** Java/TS/Vue 注释、javadoc、日志消息、面向用户的
  异常消息均使用英文；文档双语（`README.md` / `README.zh-CN.md`）。
- **文件统一 UTF-8 无 BOM。**
- **仓库中不出现机密。** 配置文件只使用环境变量占位符。启动检查器
  （`InsecureDefaultsChecker`）与 CI 扫描双重把关；绝不"临时"提交真实的
  主机、口令或密钥。
- **行为变更必须带测试。** 后端测试用 JUnit 5 + Mockito（纯单元测试，除非
  确有必要不启用 Spring 上下文）；前端测试用 Vitest + Vue Test Utils。
- **断言精确的消息契约。** 测试断言异常或日志消息时，保持断言与产出代码
  同步——消息属于运维面（故障排查时 grep 命中率很重要）。

## Pull Request 流程

1. Fork 并从 `main` 创建功能分支。
2. 完成修改；补充/调整测试。
3. 本地运行完整验证：
   - `mvn test`（后端）——全绿
   - `npm run build` + `npx vitest run`（前端）——全绿
4. PR 保持聚焦；一个 PR 一个逻辑变更。
5. PR 描述讲清 *为什么*，而不只是 *改了什么*。

CI 会在每次 push 与 PR 上运行同样的检查。

## 报告安全问题

安全漏洞请勿开公开 issue。运维指引见 `docs/secret-rotation.md`，
并请私下联系维护者。

## 许可证

参与贡献即表示同意你的贡献按 Apache License 2.0 授权（见 `LICENSE`）。
