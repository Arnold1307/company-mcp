import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { of } from 'rxjs';
import { ItemService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { ItemsComponent } from './items.component';

describe('ItemsComponent', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ItemsComponent, RouterTestingModule],
      providers: [
        { provide: ItemService, useValue: { list: jest.fn().mockReturnValue(of([])) } },
        { provide: AuthService, useValue: { currentUser: signal(null) } },
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
      ],
    }).compileComponents();
  });

  it('renders the MCP heading and embeds the skill browser', () => {
    const fixture = TestBed.createComponent(ItemsComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-head__title')?.textContent).toContain('MCP');
    expect(el.querySelector('app-skill-browser')).not.toBeNull();
  });
});
