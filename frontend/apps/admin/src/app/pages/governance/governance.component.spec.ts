import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { GovernanceService } from '@tpr/shared/api';
import { ModelApproval, RunLedgerEntry } from '@tpr/shared/types';
import { GovernanceComponent } from './governance.component';

describe('GovernanceComponent', () => {
  let fixture: ComponentFixture<GovernanceComponent>;
  let component: GovernanceComponent;
  let governance: {
    listRegistry: jest.Mock;
    saveRegistry: jest.Mock;
    ledger: jest.Mock;
    costs: jest.Mock;
  };

  const approval: ModelApproval = {
    modelId: 'ollama/llama3',
    displayName: 'Llama 3',
    provider: 'ollama',
    maxClassification: 'RESTRICTED',
    hostingType: 'ON_PREMISE',
    description: '',
    active: true,
  };

  const runs: RunLedgerEntry[] = [
    {
      laufRef: 'JIRA-1',
      skillHash: 'a'.repeat(64),
      modelId: 'ollama/llama3',
      dataClassification: 'RESTRICTED',
      costEur: 0.25,
      createdAt: '2026-11-01T10:00:00Z',
    },
    {
      laufRef: 'JIRA-2',
      skillHash: null,
      modelId: null,
      dataClassification: null,
      costEur: 0.75,
      createdAt: '2026-11-02T10:00:00Z',
    },
  ];

  beforeEach(async () => {
    governance = {
      listRegistry: jest.fn().mockReturnValue(of([approval])),
      saveRegistry: jest.fn().mockReturnValue(of(approval)),
      ledger: jest.fn().mockReturnValue(of(runs)),
      costs: jest.fn().mockReturnValue(of([])),
    };

    await TestBed.configureTestingModule({
      imports: [GovernanceComponent],
      providers: [{ provide: GovernanceService, useValue: governance }],
    }).compileComponents();

    fixture = TestBed.createComponent(GovernanceComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('loads the registry and the ledger on init', () => {
    expect(governance.listRegistry).toHaveBeenCalled();
    expect(governance.ledger).toHaveBeenCalledWith(undefined, undefined);
    expect(component.registry()).toEqual([approval]);
    expect(fixture.nativeElement.textContent).toContain('ollama/llama3');
  });

  it('sums the ledger costs', () => {
    expect(component.totalEur()).toBeCloseTo(1.0, 6);
    const total = fixture.nativeElement.querySelector('[data-testid="ledger-total"]');
    expect(total.textContent).toContain('2 runs');
  });

  it('shows an error when the registry is forbidden', () => {
    governance.listRegistry.mockReturnValueOnce(
      throwError(() => ({ status: 403, error: { error: 'FORBIDDEN', message: 'Admin role required' } })),
    );
    component.loadRegistry();
    fixture.detectChanges();

    expect(component.registryError()).toBeTruthy();
    expect(component.registry()).toEqual([approval]);
  });

  it('refuses to save an entry without a model id', () => {
    component.startNew();
    component.patch({ modelId: '   ' });
    component.save();

    expect(governance.saveRegistry).not.toHaveBeenCalled();
    expect(component.saveError()).toBe('Model id is required.');
  });

  it('saves a trimmed model id and reloads the registry', () => {
    component.startNew();
    component.patch({ modelId: '  gpt-4o  ', maxClassification: 'INTERNAL' });
    component.save();

    expect(governance.saveRegistry).toHaveBeenCalledWith(
      expect.objectContaining({ modelId: 'gpt-4o', maxClassification: 'INTERNAL' }),
    );
    expect(component.editing()).toBe(false);
    expect(governance.listRegistry).toHaveBeenCalledTimes(2);
  });

  it('applies the chosen period to the ledger query', () => {
    component.from.set('2026-11-01');
    component.to.set('2026-11-05');
    component.loadRuns();

    expect(governance.ledger).toHaveBeenLastCalledWith('2026-11-01', '2026-11-05');
  });
});
