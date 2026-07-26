import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { TprItem } from '@tpr/shared/types';
import { ItemDetailComponent } from './item-detail.component';

const item: TprItem = {
  id: '11111111-1111-4111-8111-111111111111',
  name: 'code-review',
  displayName: 'Code Review',
  description: 'Reviews code',
  type: 'TOOL',
  scopeType: 'TENANT',
  enforcement: 'PFLICHT',
};

function setup(service: Partial<Record<keyof ItemService, jest.Mock>>) {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    imports: [ItemDetailComponent, RouterTestingModule],
    providers: [
      { provide: ItemService, useValue: service },
      {
        provide: ActivatedRoute,
        useValue: { paramMap: of(convertToParamMap({ id: item.id })) },
      },
    ],
  });
  const router = TestBed.inject(Router);
  const navigate = jest.spyOn(router, 'navigate').mockResolvedValue(true);
  const fixture = TestBed.createComponent(ItemDetailComponent);
  fixture.detectChanges();
  return { fixture, component: fixture.componentInstance, router: { navigate } };
}

describe('ItemDetailComponent', () => {
  it('loads the item for the route id', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const { component } = setup({ getById });
    expect(getById).toHaveBeenCalledWith(item.id);
    expect(component.item()).toEqual(item);
    expect(component.loading()).toBe(false);
  });

  it('surfaces a load error', () => {
    const getById = jest
      .fn()
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404, error: {} })));
    const { component } = setup({ getById });
    expect(component.item()).toBeNull();
    expect(component.loadError()).toBeTruthy();
  });

  it('navigates to the edit route on edit()', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const { component, router } = setup({ getById });
    component.edit();
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items', item.id, 'edit']);
  });

  it('requires a confirmation before deleting', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const del = jest.fn().mockReturnValue(of(void 0));
    const { component } = setup({ getById, delete: del });

    expect(component.confirmingDelete()).toBe(false);
    component.askDelete();
    expect(component.confirmingDelete()).toBe(true);
    expect(del).not.toHaveBeenCalled();
  });

  it('deletes then navigates back to the list on confirm', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const del = jest.fn().mockReturnValue(of(void 0));
    const { component, router } = setup({ getById, delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(del).toHaveBeenCalledWith(item.id);
    expect(router.navigate).toHaveBeenCalledWith(['/admin/items']);
  });

  it('surfaces a 409 conflict when the delete is rejected', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const error = new HttpErrorResponse({
      status: 409,
      error: { error: 'CONFLICT', message: 'Cannot delete a PFLICHT item' },
    });
    const del = jest.fn().mockReturnValue(throwError(() => error));
    const { component, router } = setup({ getById, delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(component.deleteError()).toBe('Cannot delete a PFLICHT item');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('surfaces a 403 when the principal lacks write permission', () => {
    const getById = jest.fn().mockReturnValue(of(item));
    const error = new HttpErrorResponse({
      status: 403,
      error: { error: 'FORBIDDEN', message: 'Admin role required' },
    });
    const del = jest.fn().mockReturnValue(throwError(() => error));
    const { component } = setup({ getById, delete: del });

    component.askDelete();
    component.confirmDelete();

    expect(component.deleteError()).toBe('Admin role required');
  });
});
