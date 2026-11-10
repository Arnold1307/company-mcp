import { ComponentFixture, TestBed } from '@angular/core/testing';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import { AuditService } from '@tpr/shared/api';
import { AuditEvent } from '@tpr/shared/types';
import { AuditComponent } from './audit.component';

describe('AuditComponent', () => {
  let fixture: ComponentFixture<AuditComponent>;
  let auditService: { list: jest.Mock };
  const sample: AuditEvent = {
    id: 'e1', actorId: 'u1', action: 'ITEM_CREATED', targetType: 'ITEM', targetId: 'i1',
    details: { name: 'guide' }, occurredAt: '2026-10-27T10:00:00Z',
  };

  beforeEach(async () => {
    auditService = { list: jest.fn().mockReturnValue(of([sample])) };
    await TestBed.configureTestingModule({
      imports: [AuditComponent, RouterTestingModule],
      providers: [{ provide: AuditService, useValue: auditService }],
    }).compileComponents();
    fixture = TestBed.createComponent(AuditComponent);
    fixture.detectChanges();
  });

  it('loads and renders audit events', () => {
    expect(auditService.list).toHaveBeenCalledWith({});
    expect(fixture.nativeElement.textContent).toContain('ITEM_CREATED');
    expect(fixture.nativeElement.textContent).toContain('guide');
  });

  it('passes date and actor filters to the service', () => {
    const component = fixture.componentInstance;
    component.fromDate = '2026-10-01';
    component.toDate = '2026-10-27';
    component.actorId = 'u2';
    component.search();
    const filters = auditService.list.mock.calls.at(-1)?.[0];
    expect(filters.from).toBe(new Date(2026, 9, 1).toISOString());
    expect(filters.to).toBe(new Date(2026, 9, 27, 23, 59, 59, 999).toISOString());
    expect(filters.actor).toBe('u2');
  });
});
