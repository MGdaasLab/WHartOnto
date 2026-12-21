export type PasswordStrength = 'empty' | 'weak' | 'medium' | 'strong';
export type PasswordStrengthTone = 'danger' | 'warn' | 'success';

export interface PasswordStrengthMeta {
  label: string;
  tone: PasswordStrengthTone;
  segments: 1 | 2 | 3;
}

export const PASSWORD_STRENGTH_META: Record<Exclude<PasswordStrength, 'empty'>, PasswordStrengthMeta> = {
  weak: { label: '弱', tone: 'danger', segments: 1 },
  medium: { label: '中', tone: 'warn', segments: 2 },
  strong: { label: '强', tone: 'success', segments: 3 }
};

/**
 * 纯前端密码强度提示（非安全策略）:
 * - 空 → empty
 * - 长度 < 8 或字符类别 ≤ 1 → weak
 * - 字符类别 = 2 → medium
 * - 字符类别 ≥ 3 → strong
 * 类别: 小写 / 大写 / 数字 / 其他符号。
 */
export function evaluatePasswordStrength(password: string): PasswordStrength {
  if (!password) return 'empty';
  if (password.length < 8) return 'weak';
  const categories = countCharacterCategories(password);
  if (categories <= 1) return 'weak';
  if (categories === 2) return 'medium';
  return 'strong';
}

function countCharacterCategories(password: string): number {
  let categories = 0;
  if (/[a-z]/.test(password)) categories += 1;
  if (/[A-Z]/.test(password)) categories += 1;
  if (/[0-9]/.test(password)) categories += 1;
  if (/[^a-zA-Z0-9]/.test(password)) categories += 1;
  return categories;
}
