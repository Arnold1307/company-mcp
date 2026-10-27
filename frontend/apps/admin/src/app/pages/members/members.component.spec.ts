import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { MemberService } from '@tpr/shared/api';
import { ProjectService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { MembersComponent } from './members.component';

describe('MembersComponent', () => {
  let fixture: ComponentFixture<MembersComponent>;
  let memberService: { list: jest.Mock; setRole: jest.Mock; removeRole: jest.Mock; searchUsers: jest.Mock };
  let projectService: { list: jest.Mock };

  const members = [
    { userId: 'u1', username: 'alice', email: 'alice@example.com', scopeType: 'TENANT', scopeId: 't1', role: 'ADMIN' },
    { userId: 'u2', username: 'bob', email: 'bob@example.com', scopeType: 'PROJECT', scopeId: 'p1', role: 'VIEWER' },
  ];

  beforeEach(async () => {
    memberService = {
      list: jest.fn().mockReturnValue(of(members)),
      setRole: jest.fn().mockReturnValue(of(members[1])),
      removeRole: jest.fn().mockReturnValue(of(void 0)),
      searchUsers: jest.fn().mockReturnValue(of([])),
    };
    projectService = { list: jest.fn().mockReturnValue(of([{ id: 'p1', slug: 'demo-shop', name: 'Demo Shop' }])) };
    await TestBed.configureTestingModule({
      imports: [MembersComponent, FormsModule],
      providers: [
        { provide: MemberService, useValue: memberService },
        { provide: ProjectService, useValue: projectService },
        { provide: AuthService, useValue: { currentUser: () => ({ tenantId: 't1', username: 'alice', role: 'ADMIN' }) } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(MembersComponent);
    fixture.detectChanges();
  });

  it('renders one row per role binding', () => {
    expect(fixture.nativeElement.querySelectorAll('[data-testid="member-row"]').length).toBe(2);
  });

  it('sends the selected project role binding', () => {
    const role = fixture.nativeElement.querySelector('[data-testid="role-u2"]') as HTMLSelectElement;
    role.value = 'EDITOR';
    role.dispatchEvent(new Event('change'));
    expect(memberService.setRole).toHaveBeenCalledWith('u2', { scopeType: 'PROJECT', scopeId: 'p1', role: 'EDITOR' });
  });

  it('shows a clear message when a role change would remove the last tenant admin', () => {
    memberService.setRole.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    const role = fixture.nativeElement.querySelector('[data-testid="role-u1"]') as HTMLSelectElement;
    role.value = 'VIEWER';
    role.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('At least one tenant admin must remain.');
  });
});
