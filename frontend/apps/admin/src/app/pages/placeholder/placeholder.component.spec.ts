import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { of } from 'rxjs';
import { PlaceholderComponent } from './placeholder.component';

function configure(
  data: Record<string, unknown>,
  params: Record<string, string> = {},
) {
  return TestBed.configureTestingModule({
    imports: [PlaceholderComponent, RouterTestingModule],
    providers: [
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: { data },
          paramMap: of(convertToParamMap(params)),
        },
      },
    ],
  }).compileComponents();
}

describe('PlaceholderComponent', () => {
  it('renders the title and message from route data', async () => {
    await configure({ title: 'Projects', message: 'Project management arrives later.' });
    const fixture = TestBed.createComponent(PlaceholderComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.placeholder__title')?.textContent).toContain('Projects');
    expect(el.querySelector('.placeholder__body')?.textContent).toContain('arrives later');
  });

  it('echoes the selected item id for the detail placeholder', async () => {
    await configure({ title: 'Item detail' }, { id: 'abc-123' });
    const fixture = TestBed.createComponent(PlaceholderComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.placeholder__id')?.textContent).toContain('abc-123');
  });

  it('falls back to defaults when no route data is supplied', async () => {
    await configure({});
    const fixture = TestBed.createComponent(PlaceholderComponent);
    fixture.detectChanges();
    expect(fixture.componentInstance.title()).toBe('Coming soon');
    expect(fixture.nativeElement.querySelector('.placeholder__id')).toBeNull();
  });
});
