export type ServiceTokenScope = 'events.read' | 'events.read.all';

/** Tenant-scoped token for services that call company-mcp (`X-Company-Mcp-Token`). */
export interface ServiceToken {
  id: string;
  name: string;
  createdAt: string;
  revokedAt: string | null;
  scopes: ServiceTokenScope[];
}

export interface CreateServiceTokenRequest {
  name: string;
  scopes: ServiceTokenScope[];
}

/** `token` is returned once, at creation. */
export interface IssuedServiceToken {
  id: string;
  name: string;
  token: string;
  scopes: ServiceTokenScope[];
}
