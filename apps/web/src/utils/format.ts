/**
 * 将 ISO 时间字符串格式化为 `yyyy-MM-dd HH:mm`（24 小时制）。
 * 无法解析时返回占位符 `-`。
 */
export function formatDateTime(value?: string | null): string {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '-';
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
