import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of } from 'rxjs';
import { OrgApiService, RuleProposalApiService } from '@tpr/shared/api';
import type { RuleProposalResponse } from '@tpr/shared/types';
import { RuleProposalsComponent } from './rule-proposals.component';

describe('RuleProposalsComponent', () => {
  const baseProposal = {
    id: 'prop-1',
    sourceSystem: 'sdlc-analyzer',
    sourceId: 'OW-42',
    targetTeamId: null,
    targetTeamName: 'Backend Team',
    targetCategoryId: 'cat-1',
    title: 'Idempotency Keys für POST Endpunkte',
    description: 'Verhindert doppelte Buchungen',
    contentMarkdown: '# Idempotency',
    suggestedSlug: 'idempotency-keys',
    state: 'OPEN' as const,
    dismissedReason: null,
    acceptedSkillId: null,
    acceptedSubmissionId: null,
    version: 0,
    createdAt: '2026-11-16T08:00:00Z',
    updatedAt: '2026-11-16T08:00:00Z',
  };

  function setup(proposals: RuleProposalResponse[]) {
    const api = {
      list: jest.fn().mockReturnValue(of(proposals)),
      accept: jest.fn().mockReturnValue(of({ name: 'idempotency-keys', published: true, skillId: 'sk-1', submissionId: null, submissionKey: null, submissionState: null })),
      dismiss: jest.fn().mockReturnValue(of({ ...baseProposal, state: 'DISMISSED', dismissedReason: 'Duplicate' })),
    };
    const orgApi = {
      listCategories: jest.fn().mockReturnValue(of([{ id: 'cat-1', key: 'backend', label: 'Backend', sortOrder: 1, chip: true }])),
      scopes: jest.fn().mockReturnValue(of([{ id: 'sc-1', level: 'COMPANY', key: 'PAPPLIC', name: 'Company', mcpPath: '/mcp' }])),
    };

    TestBed.configureTestingModule({
      imports: [RuleProposalsComponent],
      providers: [
        { provide: RuleProposalApiService, useValue: api },
        { provide: OrgApiService, useValue: orgApi },
        { provide: Router, useValue: { navigate: jest.fn() } },
      ],
    });

    const fixture = TestBed.createComponent(RuleProposalsComponent);
    fixture.detectChanges();
    return { fixture, comp: fixture.componentInstance, api };
  }

  it('defaults filter to OPEN and shows accept/dismiss actions for OPEN proposals', () => {
    const { fixture, comp, api } = setup([baseProposal]);
    expect(comp.stateFilter()).toBe('OPEN');
    expect(api.list).toHaveBeenCalledWith('OPEN');
    expect(fixture.nativeElement.textContent).toContain('Als Skill übernehmen');

    // Blank reason shows validation error instead of calling API
    comp.dismissReason.set('   ');
    comp.dismiss();
    expect(comp.error()).toContain('Ablehnungsgrund');
    expect(api.dismiss).not.toHaveBeenCalled();
  });

  it('displays dismissedReason banner and hides accept controls for DISMISSED proposals', () => {
    const { fixture } = setup([{ ...baseProposal, state: 'DISMISSED', dismissedReason: 'Bereits abgedeckt' }]);
    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Bereits abgedeckt');
    expect(text).not.toContain('Als Skill übernehmen');
  });
});
