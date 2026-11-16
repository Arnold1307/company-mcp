import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { GovernanceOpsApiService, OrgApiService, SkillCatalogApiService } from '@tpr/shared/api';
import { AiGovernanceAdminComponent } from './ai-governance-admin.component';

describe('AiGovernanceAdminComponent', () => {
  it('loads AI settings, verifies audit hash chain, and triggers search reindex', () => {
    const opsApi = {
      aiSettings: jest.fn().mockReturnValue(
        of({
          routes: [{ purpose: 'DRAFT', provider: 'script', model: 'draft-demo', temperature: 0.2, maxTokens: 1000, timeoutSeconds: 30, fallbackProvider: null, fallbackModel: null }],
          providers: [{ name: 'script', type: 'SCRIPT', dataBoundary: 'LOCAL', allowed: true, keyConfigured: true }],
          maxDataBoundary: 'EU_ONLY',
          dailyTotalEur: 25,
          dailyPerUserEur: 5,
          spentTodayEur: 0,
        }),
      ),
      updateAiRoute: jest.fn().mockReturnValue(of({})),
      testAiConnection: jest.fn().mockReturnValue(of({ ok: true, latencyMs: 5, message: 'OK' })),
      listAuditEvents: jest.fn().mockReturnValue(of([])),
      verifyAuditChain: jest.fn().mockReturnValue(of({ valid: true, checked: 12, firstBrokenSeq: null })),
    };
    const orgApi = {
      listTeams: jest.fn().mockReturnValue(of([{ id: 't-1', name: 'Engineering', description: '', memberCount: 2, createdAt: '2026-11-16T08:00:00Z' }])),
      listCategories: jest.fn().mockReturnValue(of([])),
      createTeam: jest.fn().mockReturnValue(of({})),
      createCategory: jest.fn().mockReturnValue(of({})),
    };
    const catalogApi = {
      searchStatus: jest.fn().mockReturnValue(of({ totalSkills: 5, indexedSkills: 5, coveragePercent: 100 })),
      reindex: jest.fn().mockReturnValue(of(void 0)),
    };

    TestBed.configureTestingModule({
      imports: [AiGovernanceAdminComponent],
      providers: [
        { provide: GovernanceOpsApiService, useValue: opsApi },
        { provide: OrgApiService, useValue: orgApi },
        { provide: SkillCatalogApiService, useValue: catalogApi },
      ],
    });

    const fixture = TestBed.createComponent(AiGovernanceAdminComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.aiSettings()?.routes.length).toBe(1);
    expect(comp.chainStatus()?.valid).toBe(true);

    comp.verifyChain();
    expect(comp.notice()).toContain('Hash-Chain intakt');

    comp.triggerReindex();
    expect(catalogApi.reindex).toHaveBeenCalled();
  });
});
