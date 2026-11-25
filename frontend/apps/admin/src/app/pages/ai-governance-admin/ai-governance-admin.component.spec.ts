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

  it('replaces the provider picker with aliases when the gateway is on', () => {
    const opsApi = {
      aiSettings: jest.fn().mockReturnValue(
        of({
          routes: [{ purpose: 'DRAFT', provider: 'script', model: 'draft', temperature: 0.2, maxTokens: 1000, timeoutSeconds: 30, fallbackProvider: null, fallbackModel: null }],
          providers: [
            { name: 'openai', type: 'OPENAI_COMPATIBLE', dataBoundary: 'EXTERNAL', allowed: true, keyConfigured: true },
            { name: 'anthropic', type: 'ANTHROPIC', dataBoundary: 'EXTERNAL', allowed: true, keyConfigured: true },
            { name: 'ollama', type: 'OLLAMA', dataBoundary: 'LOCAL', allowed: true, keyConfigured: false },
            { name: 'script', type: 'SCRIPT', dataBoundary: 'LOCAL', allowed: true, keyConfigured: true },
          ],
          maxDataBoundary: 'EXTERNAL',
          dailyTotalEur: 20,
          dailyPerUserEur: 2,
          spentTodayEur: 0,
          gateway: true,
          aliases: ['embedding', 'standard'],
          gatewayProvider: 'openai',
        }),
      ),
      updateAiRoute: jest.fn().mockReturnValue(of({})),
      testAiConnection: jest.fn().mockReturnValue(of({ ok: true, latencyMs: 5, message: 'OK' })),
      listAuditEvents: jest.fn().mockReturnValue(of([])),
      verifyAuditChain: jest.fn().mockReturnValue(of({ valid: true, checked: 0, firstBrokenSeq: null })),
    };
    const orgApi = {
      listTeams: jest.fn().mockReturnValue(of([])),
      listCategories: jest.fn().mockReturnValue(of([])),
    };
    const catalogApi = {
      searchStatus: jest.fn().mockReturnValue(of({ totalSkills: 0, indexedSkills: 0, coveragePercent: 0 })),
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
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Gateway-Aliase');
    expect(text).toContain('Alias');
    const options = [...fixture.nativeElement.querySelectorAll('option')].map((option: HTMLOptionElement) => option.value);
    expect(options).toEqual(['draft', 'embedding', 'standard']);

    const route = fixture.componentInstance.aiSettings()!.routes[0];
    route.model = 'standard';
    fixture.componentInstance.saveRoute(route);
    expect(opsApi.updateAiRoute).toHaveBeenCalledWith('DRAFT', expect.objectContaining({ provider: 'openai', model: 'standard' }));

    fixture.componentInstance.testRoute(route);
    expect(opsApi.testAiConnection).toHaveBeenCalledWith({ purpose: 'DRAFT', provider: 'openai', model: 'standard' });
  });
});
