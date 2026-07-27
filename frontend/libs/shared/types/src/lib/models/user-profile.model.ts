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
  projects: ProjectMembership[];
}
