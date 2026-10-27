import { TprItem } from './item.model';

export interface ProjectMembership {
  id: string;
  slug: string;
  name: string;
  role: 'ADMIN' | 'EDITOR' | 'VIEWER';
}

export interface UserProfile {
  userId: string;
  tenantId: string;
  username: string;
  authType: string;
  authorities?: string[];
  /** Tenant-level role (TENANT-scoped binding); absent when the user has none. */
  role?: 'ADMIN' | 'EDITOR' | 'VIEWER';
  projects: ProjectMembership[];
}

/**
 * Evaluates whether the current user has permission to edit or delete the given catalog item.
 *
 * Rules (matching backend RBAC):
 * - Tenant Admins (ROLE_ADMIN) may edit all items in the tenant.
 * - Project items may be edited by users with ADMIN or EDITOR role on that project.
 * - User items may only be edited by the owning user.
 */
export function canUserEditItem(
  item: TprItem | null | undefined,
  user: UserProfile | null | undefined,
): boolean {
  if (!item || !user) return false;

  if (user.authorities?.includes('ROLE_ADMIN')) {
    return true;
  }

  if (item.scopeType === 'USER') {
    return item.scopeId === user.userId;
  }

  if (item.scopeType === 'PROJECT') {
    const proj = user.projects?.find((p) => p.id === item.scopeId);
    return proj?.role === 'ADMIN' || proj?.role === 'EDITOR';
  }

  return false;
}
