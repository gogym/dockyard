/** 是否生成打包分析报告（npm run report 通过 REPORT=true 打开） */
export function isReportMode(): boolean {
  return process.env.REPORT === 'true';
}
