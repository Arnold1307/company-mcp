import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { Member, SetRoleRequest, UserSummary } from '@tpr/shared/types';
import { MemberService } from './member.service';
import { API_CONFIG } from '../api.config';

describe('MemberService', () => {
  let service: MemberService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const sampleMember: Member = {
    userId: 'user-1',
    username: 'alice',
    email: 'alice@example.com',
    scopeType: 'TENANT',
    scopeId: 'tenant-1',
    role: 'ADMIN',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        MemberService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(MemberService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists members', () => {
    let result: Member[] | undefined;
    service.list().subscribe((members) => (result = members));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/members`);
    expect(req.request.method).toBe('GET');
    req.flush([sampleMember]);

    expect(result).toEqual([sampleMember]);
  });

  it('searches users with query', () => {
    const sampleUsers: UserSummary[] = [
      { id: 'user-2', username: 'bob', email: 'bob@example.com' },
    ];
    let result: UserSummary[] | undefined;
    service.searchUsers('bob').subscribe((users) => (result = users));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/users?q=bob`);
    expect(req.request.method).toBe('GET');
    req.flush(sampleUsers);

    expect(result).toEqual(sampleUsers);
  });

  it('sets role for a user', () => {
    const roleReq: SetRoleRequest = {
      scopeType: 'PROJECT',
      scopeId: 'proj-1',
      role: 'EDITOR',
    };
    let result: Member | undefined;
    service.setRole('user-2', roleReq).subscribe((m) => (result = m));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/members/user-2/roles`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(roleReq);
    req.flush({ ...sampleMember, role: 'EDITOR', scopeType: 'PROJECT', scopeId: 'proj-1' });

    expect(result?.role).toBe('EDITOR');
  });

  it('removes role for a user', () => {
    let completed = false;
    service.removeRole('user-2', 'PROJECT', 'proj-1').subscribe(() => (completed = true));

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/members/user-2/roles` &&
        r.params.get('scopeType') === 'PROJECT' &&
        r.params.get('scopeId') === 'proj-1',
    );
    expect(req.request.method).toBe('DELETE');
    req.flush(null);

    expect(completed).toBe(true);
  });
});
