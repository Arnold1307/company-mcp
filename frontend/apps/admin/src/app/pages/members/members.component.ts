import { CommonModule } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { MemberService, ProjectService, toApiError } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { Member, MemberRole, MemberScopeType, Project, SetRoleRequest, UserSummary } from '@tpr/shared/types';

@Component({
  selector: 'app-members',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './members.component.html',
  styleUrl: './members.component.scss',
})
export class MembersComponent implements OnInit {
  private readonly memberService = inject(MemberService);
  private readonly projectService = inject(ProjectService);
  private readonly authService = inject(AuthService);

  readonly members = signal<Member[]>([]);
  readonly projects = signal<Project[]>([]);
  readonly users = signal<UserSummary[]>([]);
  readonly loading = signal(true);
  readonly busy = signal(false);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  searchQuery = '';
  selectedUserId = '';
  selectedScopeType: MemberScopeType = 'PROJECT';
  selectedScopeId = '';
  selectedRole: MemberRole = 'EDITOR';

  ngOnInit(): void {
    this.loadMembers();
    if (this.selectedScopeType === 'TENANT') this.selectedScopeId = this.tenantId();
    this.projectService.list('papplic').subscribe({
      next: (projects) => {
        this.projects.set(projects);
        if (!this.selectedScopeId && projects.length) this.selectedScopeId = projects[0].id;
      },
      error: () => this.projects.set([]),
    });
  }

  loadMembers(): void {
    this.loading.set(true);
    this.memberService.list().subscribe({
      next: (members) => { this.members.set(members); this.loading.set(false); },
      error: (err: HttpErrorResponse) => { this.error.set(toApiError(err).message); this.loading.set(false); },
    });
  }

  search(): void {
    this.memberService.searchUsers(this.searchQuery.trim()).subscribe({
      next: (users) => this.users.set(users),
      error: (err: HttpErrorResponse) => this.error.set(toApiError(err).message),
    });
  }

  updateRole(member: Member, role: MemberRole): void {
    const req: SetRoleRequest = { scopeType: member.scopeType, scopeId: member.scopeId, role };
    this.memberService.setRole(member.userId, req).subscribe({
      next: () => { this.notice.set('Role updated.'); this.loadMembers(); },
      error: (err: HttpErrorResponse) => {
        this.error.set(err.status === 409
          ? 'At least one tenant admin must remain.'
          : toApiError(err).message);
        this.loadMembers();
      },
    });
  }

  removeRole(member: Member): void {
    this.memberService.removeRole(member.userId, member.scopeType, member.scopeId).subscribe({
      next: () => { this.notice.set('Role removed.'); this.loadMembers(); },
      error: (err: HttpErrorResponse) => this.error.set(err.status === 409
        ? 'At least one tenant admin must remain.'
        : toApiError(err).message),
    });
  }

  addSelectedUser(): void {
    if (!this.selectedUserId || !this.selectedScopeId || this.busy()) return;
    const req: SetRoleRequest = { scopeType: this.selectedScopeType, scopeId: this.selectedScopeId, role: this.selectedRole };
    this.busy.set(true);
    this.memberService.setRole(this.selectedUserId, req).subscribe({
      next: () => {
        this.busy.set(false);
        this.notice.set('Member role saved.');
        this.selectedUserId = '';
        this.loadMembers();
      },
      error: (err: HttpErrorResponse) => {
        this.busy.set(false);
        this.error.set(err.status === 409 ? 'At least one tenant admin must remain.' : toApiError(err).message);
      },
    });
  }

  projectName(id: string): string {
    return this.projects().find((project) => project.id === id)?.name ?? 'Project';
  }

  tenantId(): string {
    return this.authService.currentUser()?.tenantId ?? '';
  }

  scopeTypeChanged(): void {
    this.selectedScopeId = this.selectedScopeType === 'TENANT'
      ? this.tenantId()
      : (this.projects()[0]?.id ?? '');
  }
}
