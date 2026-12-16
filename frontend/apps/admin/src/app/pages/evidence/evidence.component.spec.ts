import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { API_CONFIG } from '@tpr/shared/api';
import { EvidenceDocument, EvidenceReleaseSummary } from './evidence.model';
import { EvidenceComponent } from './evidence.component';

describe('EvidenceComponent', () => {
  let fixture: ComponentFixture<EvidenceComponent>;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';
  const base = `${backendUrl}/api/v1/evidence/releases`;

  const releases: EvidenceReleaseSummary[] = [
    { releaseId: 'REL-1', projectSlug: 'demo-shop', status: 'complete', builtAt: '2026-11-14T09:00:00Z' },
    { releaseId: 'REL-2', projectSlug: 'demo-shop', status: 'with_gaps', builtAt: '2026-11-15T09:00:00Z' },
    { releaseId: 'REL-3', projectSlug: 'backend-api', status: 'complete', builtAt: '2026-11-16T09:00:00Z' },
  ];

  const gapDocument = (status: 'complete' | 'with_gaps', gaps: EvidenceDocument['gaps']): EvidenceDocument => ({
    schema_version: 'sdlc-evidence/v1',
    status,
    release: {
      id: 'REL-2',
      built_at: '2026-11-15T09:00:00Z',
      built_by: 'evidence-builder',
      environment: 'simulated',
      revision: 1,
    },
    gaps,
    integrity: { hash_algorithm: 'sha256', hash: 'sha256:abc', previous_hash: null },
  });

  function flushList(body: EvidenceReleaseSummary[]): void {
    httpMock.expectOne(base).flush(body);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EvidenceComponent, HttpClientTestingModule],
      providers: [{ provide: API_CONFIG, useValue: { backendUrl } }],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EvidenceComponent);
    fixture.detectChanges();
  });

  afterEach(() => httpMock.verify());

  it('groups the releases per project and shows vollständig or mit Lücken as traffic light', () => {
    flushList(releases);

    const projects = fixture.nativeElement.querySelectorAll('[data-testid="evidence-project"]');
    expect(Array.from(projects).map((el: HTMLElement) => el.textContent?.trim())).toEqual([
      'demo-shop',
      'backend-api',
    ]);

    const badges = Array.from(
      fixture.nativeElement.querySelectorAll('[data-testid="evidence-status"]'),
    ).map((el) => (el as HTMLElement).textContent?.trim());
    // Order follows the project groups, newest release first within a project.
    expect(badges).toEqual(['mit Lücken', 'vollständig', 'vollständig']);
  });

  it('groups releases without a project under Nicht zugeordnet', () => {
    flushList([
      { releaseId: 'REL-4', projectSlug: null, status: 'complete', builtAt: '2026-11-17T09:00:00Z' },
    ]);

    const projects = fixture.nativeElement.querySelectorAll('[data-testid="evidence-project"]');
    expect(Array.from(projects).map((el: HTMLElement) => el.textContent?.trim())).toEqual([
      'Nicht zugeordnet',
    ]);
  });

  it('lists the gaps with code, subject and reason', () => {
    flushList(releases);

    fixture.nativeElement.querySelector('[data-testid="evidence-details-REL-2"]').click();
    httpMock.expectOne(`${base}/REL-2`).flush(
      gapDocument('with_gaps', [
        { code: 'MERGE_WITHOUT_REVIEW_REPORT', subject: 'TASK-2 / ccccccc', reason: 'kein Prüfstand-Bericht' },
        { code: 'CRITERION_WITHOUT_EVIDENCE', subject: 'SPEC-GP-PASSWD AK-3', reason: 'AK-3 ohne Testbeleg' },
      ]),
    );
    fixture.detectChanges();

    const gaps = fixture.nativeElement.querySelectorAll('[data-testid="evidence-gap"]');
    expect(gaps.length).toBe(2);
    const first = gaps[0] as HTMLElement;
    expect(first.textContent).toContain('MERGE_WITHOUT_REVIEW_REPORT');
    expect(first.textContent).toContain('TASK-2 / ccccccc');
    expect(first.textContent).toContain('kein Prüfstand-Bericht');
  });

  it('shows no gaps for a complete release', () => {
    flushList(releases);

    fixture.nativeElement.querySelector('[data-testid="evidence-details-REL-1"]').click();
    httpMock.expectOne(`${base}/REL-1`).flush(gapDocument('complete', []));
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelectorAll('[data-testid="evidence-gap"]').length).toBe(0);
    expect(fixture.nativeElement.querySelector('[data-testid="evidence-no-gaps"]')).not.toBeNull();
  });

  it('links each release to its JSON, HTML and PDF download', () => {
    flushList(releases);

    const link = (testId: string): string | null =>
      fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.getAttribute('href') ?? null;

    expect(link('evidence-download-json-REL-2')).toBe(`${base}/REL-2`);
    expect(link('evidence-download-html-REL-2')).toBe(`${base}/REL-2.html`);
    expect(link('evidence-download-pdf-REL-2')).toBe(`${base}/REL-2.pdf`);
  });

  it('shows an empty state when the list is empty', () => {
    flushList([]);

    expect(fixture.nativeElement.querySelector('[data-testid="evidence-empty"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelectorAll('[data-testid="evidence-project"]').length).toBe(0);
  });

  it('explains that the endpoint is missing when the list answers 404', () => {
    httpMock.expectOne(base).flush(null, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();

    const notice = fixture.nativeElement.querySelector('[data-testid="evidence-unavailable"]');
    expect(notice).not.toBeNull();
    expect(notice.textContent).toContain('/api/v1/evidence/releases');
    expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeNull();
  });

  it('shows an alert for other errors', () => {
    httpMock.expectOne(base).flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[role="alert"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[data-testid="evidence-unavailable"]')).toBeNull();
  });
});
