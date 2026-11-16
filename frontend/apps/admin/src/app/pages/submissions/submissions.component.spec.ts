import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { BehaviorSubject, EMPTY, of } from 'rxjs';
import { OrgApiService, SubmissionApiService } from '@tpr/shared/api';
import { SubmissionsComponent } from './submissions.component';

describe('SubmissionsComponent', () => {
  function setup(canApprove: boolean, routeId: string | null = null) {
    const paramMap$ = new BehaviorSubject(convertToParamMap(routeId ? { id: routeId } : {}));
    const sub1 = {
      id: 'sub-1',
      key: 'SUB-1001',
      kind: 'NEW' as const,
      skillName: 'kafka-outbox',
      targetScopeId: 'sc-1',
      categoryId: 'cat-1',
      baseVersionId: null,
      proposedVersion: '1.0.0',
      state: 'IN_REVIEW' as const,
      authorId: 'user-bob',
      authorName: 'Bob',
      createdAt: '2026-11-16T08:00:00Z',
      submittedAt: '2026-11-16T08:01:00Z',
      decidedAt: null,
      mrBranch: null,
      mrIid: null,
      mrWebUrl: null,
      mrState: null,
      pipelineStatus: 'PASSED',
      files: [{ path: 'SKILL.md', content: '# Kafka Outbox', sizeBytes: 14 }],
    };
    const sub2 = { ...sub1, id: 'sub-2', key: 'SUB-1002', skillName: 'spring-virtual-threads' };

    const submissionApi = {
      list: jest.fn().mockReturnValue(of([sub1, sub2])),
      get: jest.fn().mockImplementation((id: string) => of(id === 'sub-2' ? sub2 : sub1)),
      checks: jest.fn().mockReturnValue(of([])),
      score: jest.fn().mockReturnValue(of({ score: 95, light: 'GREEN', blockingCount: 0, findingCount: 0 })),
      approvals: jest.fn().mockReturnValue(
        of({
          submissionState: 'IN_REVIEW',
          approvals: [],
          remainingRequired: ['CURATOR'],
          requiresSecurityChampion: false,
          canApprove,
        }),
      ),
      diff: jest.fn().mockReturnValue(of({ files: [] })),
      comments: jest.fn().mockReturnValue(of([])),
      streamEvents: jest.fn().mockReturnValue(EMPTY),
      validateLive: jest.fn().mockReturnValue(
        of({ valid: true, findings: [], score: { score: 100, light: 'GREEN', blockingCount: 0, findingCount: 0 } }),
      ),
      decide: jest.fn().mockReturnValue(of({ submissionState: 'APPROVED', approvals: [], remainingRequired: [], requiresSecurityChampion: false, canApprove: false })),
      withdraw: jest.fn().mockReturnValue(of({ ...sub1, state: 'WITHDRAWN' as const })),
    };

    const orgApi = {
      listCategories: jest.fn().mockReturnValue(of([{ id: 'cat-1', key: 'backend', label: 'Backend', sortOrder: 1, chip: true }])),
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'COMPANY', key: 'PAPPLIC', name: 'Company', mcpPath: '/mcp/t/papplic' }])),
    };

    TestBed.configureTestingModule({
      imports: [SubmissionsComponent, RouterTestingModule],
      providers: [
        { provide: SubmissionApiService, useValue: submissionApi },
        { provide: OrgApiService, useValue: orgApi },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: paramMap$.asObservable(),
            snapshot: { paramMap: paramMap$.value },
          },
        },
      ],
    });

    const fixture = TestBed.createComponent(SubmissionsComponent);
    fixture.detectChanges();
    return { fixture, comp: fixture.componentInstance, submissionApi, paramMap$ };
  }

  it('selects submission matching route :id parameter', () => {
    const { comp } = setup(true, 'sub-2');
    expect(comp.selected()?.id).toBe('sub-2');
    expect(comp.selected()?.key).toBe('SUB-1002');
  });

  it('disables Approve button and renders four-eyes hint when canApprove is false', () => {
    const { fixture, comp } = setup(false);
    comp.detailTab.set('release');
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Vier-Augen-Prinzip');
    const buttons = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const approveBtn = buttons.find((b) => b.textContent?.trim() === 'Approve');
    expect(approveBtn).toBeDefined();
    expect(approveBtn?.disabled).toBe(true);
  });

  it('enables Approve button when canApprove is true and calls decide API', () => {
    const { fixture, comp, submissionApi } = setup(true);
    comp.detailTab.set('release');
    fixture.detectChanges();

    const buttons = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const approveBtn = buttons.find((b) => b.textContent?.trim() === 'Approve');
    expect(approveBtn?.disabled).toBe(false);

    comp.decisionComment.set('Freigegeben');
    approveBtn?.click();
    expect(submissionApi.decide).toHaveBeenCalledWith('sub-1', { decision: 'APPROVE', comment: 'Freigegeben' });
  });

  it('requires two-step inline confirmation before withdrawing a submission', () => {
    const { fixture, comp, submissionApi } = setup(true);
    expect(comp.confirmWithdraw()).toBe(false);

    const buttons1 = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const withdrawBtn = buttons1.find((b) => b.textContent?.trim() === 'Zurückziehen');
    expect(withdrawBtn).toBeDefined();
    withdrawBtn?.click();
    fixture.detectChanges();

    expect(comp.confirmWithdraw()).toBe(true);
    expect(submissionApi.withdraw).not.toHaveBeenCalled();

    const buttons2 = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const confirmBtn = buttons2.find((b) => b.textContent?.trim() === 'Zurückziehen bestätigen');
    expect(confirmBtn).toBeDefined();
    confirmBtn?.click();

    expect(submissionApi.withdraw).toHaveBeenCalledWith('sub-1');
    expect(comp.confirmWithdraw()).toBe(false);
  });
});
