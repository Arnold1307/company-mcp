export interface PersonalAccessToken {
  id: string;
  name: string;
  tokenPrefix: string;
  createdAt: string;
  lastUsedAt: string | null;
  expiresAt: string | null;
}

export interface CreateTokenRequest {
  name: string;
  expiresAt?: string | null;
}

export interface CreatedTokenResponse extends PersonalAccessToken {
  token: string;
}
