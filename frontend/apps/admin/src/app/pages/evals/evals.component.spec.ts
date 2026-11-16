import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { EvalApiService } from '@tpr/shared/api';
import { EvalsComponent } from './evals.component';

describe('EvalsComponent', () => {
  it('loads models, updates mustContain and mustNotContain assertions, and executes an eval run', () => {
    const evalApi = {
      models: jest.fn().mockReturnValue(of([{ provider: 'script', model: 'script/deterministic', label: 'Deterministic Script' }])),
      listRuns: jest.fn().mockReturnValue(of([])),
      run: jest.fn().mockReturnValue(
        of({
          id: 'run-1',
          createdAt: '2026-11-16T08:00:00Z',
          cells: [],
          summary: [{ skill: 'Standard Skill v1', model: 'script/deterministic', passed: 1, total: 1, passRate: 100, avgLatencyMs: 5 }],
        }),
      ),
      getRun: jest.fn(),
      deleteRun: jest.fn().mockReturnValue(of(undefined)),
    };

    TestBed.configureTestingModule({
      imports: [EvalsComponent],
      providers: [{ provide: EvalApiService, useValue: evalApi }],
    });

    const fixture = TestBed.createComponent(EvalsComponent);
    const comp = fixture.componentInstance;
    fixture.detectChanges();

    expect(comp.models().length).toBe(1);
    comp.updateMustContain(0, 'virtual, ProblemDetail');
    comp.updateMustNotContain(0, 'Thread.sleep, synchronized');

    expect(comp.cases()[0].mustContain).toEqual(['virtual', 'ProblemDetail']);
    expect(comp.cases()[0].mustNotContain).toEqual(['Thread.sleep', 'synchronized']);

    comp.runEval();
    expect(evalApi.run).toHaveBeenCalled();
    expect(comp.result()?.summary[0].passRate).toBe(100);
  });
});
