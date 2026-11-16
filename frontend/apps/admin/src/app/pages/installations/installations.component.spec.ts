import { TestBed } from '@angular/core/testing';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import { InstallationApiService, OrgApiService } from '@tpr/shared/api';
import { InstallationsComponent } from './installations.component';

describe('InstallationsComponent', () => {
  it('loads installations, budget, manifest, mcpConfig and upgrades a skill', () => {
    const inst = {
      id: 'inst-1',
      skillId: 'sk-1',
      skillName: 'spring-boot-architecture-pro',
      category: 'backend',
      versionRange: '^1.0.0',
      resolvedVersion: '1.1.0',
      channel: 'STABLE',
      isRevoked: false,
      fixedByVersion: null,
      hasUpdate: true,
      latestCompatibleVersion: '1.2.0',
      installedAt: '2026-11-16T08:00:00Z',
      source: 'MANUAL',
    };

    const installApi = {
      list: jest.fn().mockReturnValue(of([inst])),
      updates: jest.fn().mockReturnValue(of({ totalInstalled: 1, updatesAvailable: 1, revokedCount: 0, items: [] })),
      contextBudget: jest.fn().mockReturnValue(of({ skillCount: 1, totalEstimatedTokens: 250, limitTokens: 8000, overBudget: false, items: [] })),
      manifest: jest.fn().mockReturnValue(of({ kanonYaml: 'skills: []', lockYaml: 'locked: []' })),
      mcpConfig: jest.fn().mockReturnValue(of({ projectKey: 'DEMO-SHOP', mcpUrl: 'http://localhost:8080/mcp', jsonSnippet: '{}' })),
      upgradeSingle: jest.fn().mockReturnValue(of(inst)),
      uninstall: jest.fn().mockReturnValue(of(undefined)),
    };
    const orgApi = {
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'PROJECT', key: 'DEMO-SHOP', name: 'Demo Shop', mcpPath: '/mcp' }])),
    };

    TestBed.configureTestingModule({
      imports: [InstallationsComponent, RouterTestingModule],
      providers: [
        { provide: InstallationApiService, useValue: installApi },
        { provide: OrgApiService, useValue: orgApi },
      ],
    });

    const fixture = TestBed.createComponent(InstallationsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.scopeKey()).toBe('DEMO-SHOP');
    expect(comp.installations().length).toBe(1);
    expect(comp.budget()?.totalEstimatedTokens).toBe(250);

    comp.upgradeSingle(inst);
    expect(installApi.upgradeSingle).toHaveBeenCalledWith('inst-1');
    expect(comp.notice()).toContain('aktualisiert');

    const buttons1 = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const removeBtn = buttons1.find((b) => b.textContent?.trim() === 'Entfernen');
    expect(removeBtn).toBeDefined();
    removeBtn?.click();
    fixture.detectChanges();

    expect(comp.confirmUninstallId()).toBe('inst-1');
    expect(installApi.uninstall).not.toHaveBeenCalled();

    const buttons2 = Array.from(fixture.nativeElement.querySelectorAll('button')) as HTMLButtonElement[];
    const confirmBtn = buttons2.find((b) => b.textContent?.trim() === 'Entfernen bestätigen');
    expect(confirmBtn).toBeDefined();
    confirmBtn?.click();

    expect(installApi.uninstall).toHaveBeenCalledWith('inst-1');
    expect(comp.confirmUninstallId()).toBeNull();
  });
});
