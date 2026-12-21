import type { ProjectPermission } from './types';

export function hasPermission(permissions: readonly ProjectPermission[] | undefined, permission: ProjectPermission) {
  return Boolean(permissions?.includes(permission));
}
