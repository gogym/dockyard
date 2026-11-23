/**
 * 业务主键（雪花 ID）在链路上的类型：后端对超出 JS 安全整数（±(2^53-1)）的 Long
 * 序列化为字符串，故 19 位 ID 运行时恒为 string；安全范围内仍为 number。
 * 约定：ID 一律当不透明值透传，禁止 Number()/算术；可能来自 URL/localStorage 的一侧需
 * 比较时用 String(a) === String(b) 归一。
 */
export type Id = number | string;
