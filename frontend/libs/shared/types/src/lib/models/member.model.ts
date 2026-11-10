export type MemberRole = 'ADMIN' | 'EDITOR' | 'VIEWER';
export type MemberScopeType = 'TENANT' | 'PROJECT';

/** One role binding of a tenant member (`GET /api/v1/members`). */
export interface Member {
  userId: string;
  username: string;
  email: string;
  scopeType: MemberScopeType;
  scopeId: string;
  role: MemberRole;
}

/** Body of `PUT /api/v1/members/{userId}/roles`. */
export interface SetRoleRequest {
  scopeType: MemberScopeType;
  scopeId: string;
  role: MemberRole;
}

/** Result row of `GET /api/v1/users?q=`. */
export interface UserSummary {
  id: string;
  username: string;
  email: string;
}
