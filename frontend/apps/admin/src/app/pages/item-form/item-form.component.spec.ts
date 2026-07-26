import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { TprItem } from '@tpr/shared/types';
import { ItemFormComponent } from './item-form.component';

const existingItem: TprItem = {
  id: '11111111-1111-4111-8111-111111111111',
  name: 'code-review',
  displayName: 'Code Review',
  description: 'Reviews code',
  type: 'TOOL',
  scopeType: 'TENANT',
  enforcement: 'STANDARD',
};

function setupCreate(service: Partial<Record<keyof ItemService, jest.Mock>>) {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    imports: [ItemFormComponent, RouterTestingModule],
    providers: [
      { provide: ItemService, useValue: service },
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: {
            data: { mode: 'create' },
            paramMap: convertToParamMap({}),
          },
        },
      },
    ],
  });
  const router = TestBed.inject(Router);
  const navigate = jest.spyOn(router, 'navigate').mockResolvedValue(true);
  const fixture = TestBed.createComponent(ItemFormComponent);
  fixture.detectChanges();
  return { fixture, component: fixture.componentInstance, router: { navigate } };
}

function setupEdit(service: Partial<Record<keyof ItemService, jest.Mock>>) {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    imports: [ItemFormComponent, RouterTestingModule],
    providers: [
      { provide: ItemService, useValue: service },
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: {
            data: { mode: 'edit' },
            paramMap: convertToParamMap({ id: existingItem.id }),
          },
        },
      },
    ],
  });
  const router = TestBed.inject(Router);
  const navigate = jest.spyOn(router, 'navigate').mockResolvedValue(true);
  const fixture = TestBed.createComponent(ItemFormComponent);
  fixture.detectChanges();
  return { fixture, component: fixture.componentInstance, router: { navigate } };
}

const validCreateValues = {
  name: 'code-review',
  displayName: 'Code Review',
  description: 'Reviews code',
  type: 'TOOL' as const,
  scopeType: 'TENANT' as const,
  scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
  enforcement: 'STANDARD' as const,
};

describe('ItemFormComponent — create mode', () => {
  it('starts in create mode with an invalid, empty form', () => {
    const { component } = setupCreate({ create: jest.fn() });
    expect(component.isEdit()).toBe(false);
    expect(component.form.valid).toBe(false);
  });

  it('flags every required field once a submit is attempted', () => {
    const { component } = setupCreate({ create: jest.fn() });
    component.submit();
    expect(component.fieldError('name')).toContain('required');
    expect(component.fieldError('displayName')).toContain('required');
    expect(component.fieldError('type')).toContain('required');
    expect(component.fieldError('scopeType')).toContain('required');
    expect(component.fieldError('scopeId')).toContain('required');
    expect(component.fieldError('enforcement')).toContain('required');
  });

  it('rejects a scopeId that is not a UUID', () => {
    const { component } = setupCreate({ create: jest.fn() });
    component.form.patchValue({ ...validCreateValues, scopeId: 'not-a-uuid' });
    component.submit();
    expect(component.form.controls.scopeId.valid).toBe(false);
    expect(component.fieldError('scopeId')).toContain('UUID');
  });

  it('does not call the service while the form is invalid', () => {
    const create = jest.fn();
    const { component } = setupCreate({ create });
    component.submit();
    expect(create).not.toHaveBeenCalled();
  });

  it('creates the item and navigates to its detail page on success', () => {
    const create = jest.fn().mockReturnValue(of(existingItem));
    const { component, router } = setupCreate({ create });

    component.form.setValue(validCreateValues);
    component.submit();

    expect(create).toHaveBeenCalledWith({
      name: 'code-review',
      displayName: 'Code Review',
      description: 'Reviews code',
      type: 'TOOL',
      scopeType: 'TENANT',
      scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
      enforcement: 'STANDARD',
    });
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items', existingItem.id]);
  });

  it('omits an empty description from the payload', () => {
    const create = jest.fn().mockReturnValue(of(existingItem));
    const { component } = setupCreate({ create });
    component.form.setValue({ ...validCreateValues, description: '   ' });
    component.submit();
    expect(create.mock.calls[0][0].description).toBeUndefined();
  });

  it('maps a 400 validation response to per-field errors', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: {
        error: 'BAD_REQUEST',
        message: 'Validation failed',
        fields: { name: 'name is required' },
      },
    });
    const create = jest.fn().mockReturnValue(throwError(() => error));
    const { component } = setupCreate({ create });

    component.form.setValue(validCreateValues);
    component.submit();

    expect(component.serverFieldErrors()['name']).toBe('name is required');
    expect(component.fieldError('name')).toBe('name is required');
  });

  it('maps a 403 to a form-level permission banner', () => {
    const error = new HttpErrorResponse({
      status: 403,
      error: { error: 'FORBIDDEN', message: 'Admin role required' },
    });
    const create = jest.fn().mockReturnValue(throwError(() => error));
    const { component } = setupCreate({ create });

    component.form.setValue(validCreateValues);
    component.submit();

    expect(component.formError()).toBe('Admin role required');
    expect(component.submitting()).toBe(false);
  });
});

describe('ItemFormComponent — edit mode', () => {
  it('loads the item and pre-fills the mutable fields', () => {
    const getById = jest.fn().mockReturnValue(of(existingItem));
    const { component } = setupEdit({ getById });

    expect(getById).toHaveBeenCalledWith(existingItem.id);
    expect(component.isEdit()).toBe(true);
    expect(component.form.controls.displayName.value).toBe('Code Review');
    expect(component.form.controls.enforcement.value).toBe('STANDARD');
  });

  it('disables the immutable name / type / scope fields', () => {
    const getById = jest.fn().mockReturnValue(of(existingItem));
    const { component } = setupEdit({ getById });

    expect(component.form.controls.name.disabled).toBe(true);
    expect(component.form.controls.type.disabled).toBe(true);
    expect(component.form.controls.scopeType.disabled).toBe(true);
    expect(component.form.controls.scopeId.disabled).toBe(true);
    expect(component.form.controls.displayName.disabled).toBe(false);
  });

  it('submits only the mutable attributes via update', () => {
    const getById = jest.fn().mockReturnValue(of(existingItem));
    const update = jest.fn().mockReturnValue(of(existingItem));
    const { component, router } = setupEdit({ getById, update });

    component.form.patchValue({
      displayName: 'Code Review v2',
      description: 'Updated',
      enforcement: 'PFLICHT',
    });
    component.submit();

    expect(update).toHaveBeenCalledWith(existingItem.id, {
      displayName: 'Code Review v2',
      description: 'Updated',
      enforcement: 'PFLICHT',
    });
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items', existingItem.id]);
  });

  it('surfaces a fatal load error', () => {
    const getById = jest
      .fn()
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404, error: {} })));
    const { component } = setupEdit({ getById });
    expect(component.loadError()).toBeTruthy();
  });
});
