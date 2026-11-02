export interface Member {
  userId: string;
  username: string;
  email: string;
  scopeType: 'TENANT' | 'PROJECT';
  scopeId: string;
  role: 'ADMIN' | 'EDITOR' | 'VIEWER';
}

export interface UserSummary {
  id: string;
  username: string;
  email: string;
}

export interface SetRoleRequest {
  scopeType: 'TENANT' | 'PROJECT';
  scopeId: string;
  role: 'ADMIN' | 'EDITOR' | 'VIEWER';
}
