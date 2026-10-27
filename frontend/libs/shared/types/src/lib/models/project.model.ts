export interface Project {
  id: string;
  slug: string;
  name: string;
}

export interface ResolvedMcpItem {
  itemId: string;
  name: string;
  displayName: string;
  description: string;
  type: 'TOOL' | 'PROMPT' | 'RESOURCE';
  scopeType: 'TENANT' | 'PROJECT' | 'USER';
  versionNumber: string;
  contentType: string;
  versionId?: string;
}