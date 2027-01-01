import { TestBed } from '@angular/core/testing';
import { DomSanitizer } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import {
  EvalApiService,
  GovernanceOpsApiService,
  InstallationApiService,
  NotificationApiService,
  OrgApiService,
  RuleProposalApiService,
  SkillCatalogApiService,
} from '@tpr/shared/api';
import { appRoutes } from '../../app.routes';
import { SafeMarkdownPipe } from '../../pipes/markdown.pipe';
import { SkillsCatalogComponent } from './skills-catalog.component';
import { EvalsComponent } from '../evals/evals.component';
import { RuleProposalsComponent } from '../rule-proposals/rule-proposals.component';
import { NotificationsComponent } from '../notifications/notifications.component';

describe('Consolidated Skill Governance Frontend', () => {
  it('registers all consolidated admin child routes', () => {
    const adminRoute = appRoutes.find((r) => r.path === 'admin');
    const paths = (adminRoute?.children ?? []).map((c) => c.path);
    expect(paths).toEqual(
      expect.arrayContaining([
        'skills',
        'skills/:name',
        'my-skills',
        'discover',
        'evals',
        'proposals',
        'submissions',
        'submissions/:id',
        'installations',
        'notifications',
        'ai-governance',
      ]),
    );
  });

  it('SafeMarkdownPipe escapes raw HTML and formats markdown', () => {
    TestBed.configureTestingModule({
      providers: [SafeMarkdownPipe],
    });
    const pipe = TestBed.inject(SafeMarkdownPipe);
    const sanitizer = TestBed.inject(DomSanitizer);
    const result = pipe.transform('# Title\n\n<script>alert(1)</script>\n\n**bold** and `code`');
    const html = sanitizer.sanitize(1, result) ?? String(result);
    expect(html).toContain('<h1>Title</h1>');
    expect(html).toContain('&lt;script&gt;alert(1)&lt;/script&gt;');
    expect(html).toContain('<strong>bold</strong>');
    expect(html).toContain('<code class="sk-inline-code">code</code>');
  });

  it('SkillsCatalogComponent loads skills, facets, metrics and toggles likes', () => {
    const sampleSkill = {
      id: 'sk-1',
      name: 'spring-virtual-threads',
      title: 'Spring Virtual Threads',
      description: 'Use Java 21 virtual threads',
      categoryKey: 'backend',
      categoryLabel: 'Backend',
      scopeKey: 'company',
      scopeLevel: 'COMPANY' as const,
      verified: true,
      locked: false,
      qualityScore: 95,
      latestVersion: '1.2.0',
      ratingAvg: 4.8,
      ratingCount: 4,
      likeCount: 3,
      likedByMe: false,
      installCount: 10,
      roles: ['BACKEND'],
      updatedAt: '2026-11-16T08:00:00Z',
    };

    const catalogApi = {
      search: jest.fn().mockReturnValue(of({ items: [sampleSkill], total: 1, page: 0, size: 18 })),
      facets: jest.fn().mockReturnValue(of({ categories: [], levels: [], platforms: [] })),
      trends: jest.fn().mockReturnValue(of([])),
      toggleLike: jest.fn().mockReturnValue(of({ liked: true, likeCount: 4 })),
    };
    const orgApi = {
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'PROJECT', key: 'demo-shop', name: 'Demo Shop', mcpPath: '/mcp/t/papplic/p/demo-shop' }])),
    };
    const installApi = { install: jest.fn().mockReturnValue(of({})) };
    const opsApi = {
      metrics: jest.fn().mockReturnValue(of({
        totalSkills: 1,
        verifiedSkills: 1,
        totalInstallations: 10,
        openSubmissions: 0,
        pendingProposals: 0,
        evalRunsLast7Days: 0,
      })),
      recommendations: jest.fn().mockReturnValue(of([])),
    };

    TestBed.configureTestingModule({
      imports: [SkillsCatalogComponent, RouterTestingModule],
      providers: [
        { provide: SkillCatalogApiService, useValue: catalogApi },
        { provide: OrgApiService, useValue: orgApi },
        { provide: InstallationApiService, useValue: installApi },
        { provide: GovernanceOpsApiService, useValue: opsApi },
      ],
    });

    const fixture = TestBed.createComponent(SkillsCatalogComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.skills().length).toBe(1);
    expect(fixture.nativeElement.textContent).toContain('Spring Virtual Threads');
    comp.toggleLike(sampleSkill, new Event('click'));
    expect(comp.skills()[0].likedByMe).toBe(true);
    expect(comp.skills()[0].likeCount).toBe(4);

    comp.q.set('spring');
    comp.selectCategory('backend');
    expect(catalogApi.search).toHaveBeenLastCalledWith(
      expect.objectContaining({ q: 'spring', category: 'backend', page: 0 }),
    );
  });

  it('EvalsComponent loads models and runs evaluation benchmark', () => {
    const evalApi = {
      models: jest.fn().mockReturnValue(of([{ provider: 'SCRIPT', model: 'eval-demo', label: 'Demo (Script)' }])),
      listRuns: jest.fn().mockReturnValue(of([])),
      run: jest.fn().mockReturnValue(of({
        runId: 'run-1',
        createdAt: '2026-11-16T08:00:00Z',
        results: [],
      })),
      getRun: jest.fn(),
    };

    TestBed.configureTestingModule({
      imports: [EvalsComponent],
      providers: [{ provide: EvalApiService, useValue: evalApi }],
    });

    const fixture = TestBed.createComponent(EvalsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.models().length).toBe(1);
    comp.runEval();
    expect(evalApi.run).toHaveBeenCalled();
    expect(comp.result()?.runId).toBe('run-1');
  });

  it('RuleProposalsComponent loads proposals and navigates when accepted', () => {
    const proposal = {
      id: 'prop-1',
      title: 'Enforce ProblemDetail',
      suggestedSlug: 'enforce-problem-detail',
      targetCategoryId: 'cat-1',
      markdownContent: '# ProblemDetail',
      state: 'OPEN' as const,
      sourceSystem: 'sdlc-analyzer',
      sourceId: 'OW-1',
      targetTeamId: null,
      targetTeamName: null,
      dismissedReason: null,
      acceptedSkillId: null,
      acceptedSubmissionId: null,
      description: 'Use RFC 9457 ProblemDetail',
      version: 0,
      createdAt: '2026-11-16T08:00:00Z',
      updatedAt: '2026-11-16T08:00:00Z',
    };
    const api = {
      list: jest.fn().mockReturnValue(of([proposal])),
      accept: jest.fn().mockReturnValue(of({
        name: 'enforce-problem-detail', published: false, skillId: null,
        submissionId: 'sub-7', submissionKey: 'SUB-1007', submissionState: 'IN_REVIEW',
      })),
      dismiss: jest.fn().mockReturnValue(of(void 0)),
    };
    const orgApi = {
      listCategories: jest.fn().mockReturnValue(of([{ id: 'cat-1', key: 'backend', label: 'Backend', sortOrder: 1, chip: true }])),
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'COMPANY', key: 'company', name: 'Company', mcpPath: '/mcp/t/papplic' }])),
    };
    const router = { navigate: jest.fn() };

    TestBed.configureTestingModule({
      imports: [RuleProposalsComponent],
      providers: [
        { provide: RuleProposalApiService, useValue: api },
        { provide: OrgApiService, useValue: orgApi },
        { provide: Router, useValue: router },
      ],
    });

    const fixture = TestBed.createComponent(RuleProposalsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.proposals().length).toBe(1);
    comp.accept();
    expect(api.accept).toHaveBeenCalledWith('prop-1', expect.objectContaining({ slug: 'enforce-problem-detail' }));
    expect(router.navigate).toHaveBeenCalledWith(['/admin/submissions', 'sub-7']);
  });

  it('NotificationsComponent lists notifications and marks all read', () => {
    const notifApi = {
      list: jest.fn().mockReturnValue(of({
        items: [{ id: 'n-1', type: 'SUBMISSION_APPROVED', title: 'Skill approved', createdAt: '2026-11-16T08:00:00Z' }],
        unreadCount: 1,
        total: 1,
      })),
      markRead: jest.fn().mockReturnValue(of(void 0)),
      markAllRead: jest.fn().mockReturnValue(of(void 0)),
    };

    TestBed.configureTestingModule({
      imports: [NotificationsComponent, RouterTestingModule],
      providers: [{ provide: NotificationApiService, useValue: notifApi }],
    });

    const fixture = TestBed.createComponent(NotificationsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.unreadCount()).toBe(1);
    comp.markAllRead();
    expect(notifApi.markAllRead).toHaveBeenCalled();
  });
});
