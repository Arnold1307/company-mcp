import { TprItem, UserProfile, canUserEditItem } from '@tpr/shared/types';

describe('canUserEditItem', () => {
  const aliceAdmin: UserProfile = {
    userId: 'alice-id',
    tenantId: 'tenant-id',
    username: 'alice',
    authType: 'oauth2',
    authorities: ['ROLE_ADMIN'],
    projects: [],
  };

  const bobEditor: UserProfile = {
    userId: 'bob-id',
    tenantId: 'tenant-id',
    username: 'bob',
    authType: 'oauth2',
    authorities: ['ROLE_USER'],
    projects: [
      {
        id: 'proj-1',
        slug: 'demo-shop',
        name: 'Demo Shop',
        role: 'EDITOR',
      },
    ],
  };

  const carolViewer: UserProfile = {
    userId: 'carol-id',
    tenantId: 'tenant-id',
    username: 'carol',
    authType: 'oauth2',
    authorities: ['ROLE_USER'],
    projects: [
      {
        id: 'proj-1',
        slug: 'demo-shop',
        name: 'Demo Shop',
        role: 'VIEWER',
      },
    ],
  };

  const tenantItem: TprItem = {
    id: 'item-tenant',
    name: 'tenant-item',
    displayName: 'Tenant Item',
    description: '',
    type: 'TOOL',
    scopeType: 'TENANT',
    scopeId: 'tenant-id',
  };

  const projectItem: TprItem = {
    id: 'item-proj',
    name: 'project-item',
    displayName: 'Project Item',
    description: '',
    type: 'TOOL',
    scopeType: 'PROJECT',
    scopeId: 'proj-1',
  };

  const bobUserItem: TprItem = {
    id: 'item-bob',
    name: 'bob-item',
    displayName: 'Bob Item',
    description: '',
    type: 'TOOL',
    scopeType: 'USER',
    scopeId: 'bob-id',
  };

  it('allows Tenant Admin to edit any item (TENANT, PROJECT, USER)', () => {
    expect(canUserEditItem(tenantItem, aliceAdmin)).toBe(true);
    expect(canUserEditItem(projectItem, aliceAdmin)).toBe(true);
    expect(canUserEditItem(bobUserItem, aliceAdmin)).toBe(true);
  });

  it('allows Project Editor to edit project item', () => {
    expect(canUserEditItem(projectItem, bobEditor)).toBe(true);
  });

  it('forbids Project Viewer from editing project item', () => {
    expect(canUserEditItem(projectItem, carolViewer)).toBe(false);
  });

  it('forbids non-admin from editing tenant item', () => {
    expect(canUserEditItem(tenantItem, bobEditor)).toBe(false);
    expect(canUserEditItem(tenantItem, carolViewer)).toBe(false);
  });

  it('allows owner to edit their user item, forbids others', () => {
    expect(canUserEditItem(bobUserItem, bobEditor)).toBe(true);
    expect(canUserEditItem(bobUserItem, carolViewer)).toBe(false);
  });

  it('returns false when item or user is null', () => {
    expect(canUserEditItem(null, bobEditor)).toBe(false);
    expect(canUserEditItem(projectItem, null)).toBe(false);
  });
});
