/**
 * 出网代理地址的校验规则（服务器表单用）。
 *
 * 同一个值在四个地方被判定，必须同出一源，否则「这里放行、那里报错」：
 * 1. `CommandValidator.PROXY_URL_REGEX` —— 构建时，值即将拼进 git 命令前
 * 2. `ServerSaveReq.gitProxy` / `LocalServerReq.gitProxy` 的 `@Pattern` —— 保存时
 * 3. 本文件 —— 表单即时反馈
 *
 * 字符集是闭合白名单而非「除了 @ 都行」：这个值会进入带引号的 shell 参数，
 * 所以空格、引号与 `; | & $ \` ( ) < > \ ! *` 全部拒绝，`%` 也拒绝（cmd 在双引号内
 * 仍会展开 `%VAR%`）。scheme 仅 http(s)，凭据可选，端口 1-5 位数字。
 *
 * 放宽这里等于允许保存一个构建阶段必然失败（更糟是被注入）的地址，改动前先跑 proxy-rule.spec.ts。
 */
export const PROXY_URL_PATTERN =
  /^(?:|https?:\/\/(?:[A-Za-z0-9._~+=:-]+@)?[A-Za-z0-9._-]+(?::\d{1,5})?\/?)$/;
