import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of } from 'rxjs';
import { OrgApiService, PersonalSkillApiService } from '@tpr/shared/api';
import { MySkillsComponent } from './my-skills.component';

describe('MySkillsComponent', () => {
  it('loads personal skills, runs AI audit, applies improvement and saves version', () => {
    const initialSkill = {
      id: 'ps-1',
      name: 'Checklist',
      description: 'Mindestens zehn Zeichen Beschreibung',
      triggerContext: 'Bei PRs',
      contentMarkdown: '# Checklist\n- Punkt 1',
      currentVersionNumber: 1,
      activeVersionNumber: 1,
      latestVersionNumber: 1,
      createdAt: '2026-11-16T08:00:00Z',
      updatedAt: '2026-11-16T08:00:00Z',
    };
    const updatedSkill = { ...initialSkill, currentVersionNumber: 2, latestVersionNumber: 2, contentMarkdown: '# Improved Checklist' };

    const api = {
      listMine: jest.fn().mockReturnValue(of([initialSkill])),
      listVersions: jest.fn().mockReturnValue(of([])),
      audit: jest.fn().mockReturnValue(
        of({
          score: 88,
          status: 'GOOD',
          findings: ['Klar strukturiert'],
          improvedContentMarkdown: '# Improved Checklist',
        }),
      ),
      update: jest.fn().mockReturnValue(of(updatedSkill)),
      save: jest.fn().mockReturnValue(of(initialSkill)),
      delete: jest.fn().mockReturnValue(of(void 0)),
      activateVersion: jest.fn().mockReturnValue(of(initialSkill)),
    };
    const orgApi = {
      listCategories: jest.fn().mockReturnValue(of([{ id: 'cat-1', key: 'backend', label: 'Backend', sortOrder: 1, chip: true }])),
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'PROJECT', key: 'DEMO-SHOP', name: 'Demo', mcpPath: '/mcp' }])),
    };

    TestBed.configureTestingModule({
      imports: [MySkillsComponent],
      providers: [
        { provide: PersonalSkillApiService, useValue: api },
        { provide: OrgApiService, useValue: orgApi },
        { provide: Router, useValue: { navigate: jest.fn() } },
      ],
    });

    const fixture = TestBed.createComponent(MySkillsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.skills().length).toBe(1);
    expect(comp.name()).toBe('Checklist');

    comp.runAudit();
    expect(comp.auditResult()?.score).toBe(88);

    comp.applyImproved();
    expect(comp.contentMarkdown()).toBe('# Improved Checklist');

    comp.save();
    expect(api.update).toHaveBeenCalledWith(
      'ps-1',
      expect.objectContaining({ contentMarkdown: '# Improved Checklist' }),
    );
  });

  it('opens the submission instead of the catalog when a second person has to approve', () => {
    const skill = {
      id: 'ps-1', name: 'Checklist', description: 'Mindestens zehn Zeichen Beschreibung', contentMarkdown: '# Checklist',
      publishedSkillSlug: null, submissionId: null as string | null, currentVersionNumber: 1,
    };
    const api = {
      listMine: jest.fn().mockReturnValue(of([skill])),
      listVersions: jest.fn().mockReturnValue(of([])),
      publishToTeam: jest.fn().mockReturnValue(of({ ...skill, submissionId: 'sub-1' })),
    };
    const navigate = jest.fn();
    TestBed.configureTestingModule({
      imports: [MySkillsComponent],
      providers: [
        { provide: PersonalSkillApiService, useValue: api },
        { provide: OrgApiService, useValue: { listCategories: () => of([]), scopes: () => of([]) } },
        { provide: Router, useValue: { navigate } },
      ],
    });
    const fixture = TestBed.createComponent(MySkillsComponent);
    fixture.detectChanges();

    fixture.componentInstance.publishToTeam();
    expect(navigate).toHaveBeenCalledWith(['/admin/submissions', 'sub-1']);

    api.publishToTeam.mockReturnValue(of({ ...skill, publishedSkillSlug: 'checklist' }));
    fixture.componentInstance.publishToTeam();
    expect(navigate).toHaveBeenLastCalledWith(['/admin/skills', 'checklist']);
  });
});
