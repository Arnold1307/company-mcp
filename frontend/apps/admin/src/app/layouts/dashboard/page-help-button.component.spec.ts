import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import {
  PageHelpButtonComponent,
  getPageHelp,
} from './page-help-button.component';

describe('PageHelpButtonComponent', () => {
  it('provides page-specific help for the primary admin routes', () => {
    expect(getPageHelp('/admin/my-skills').title).toBe('Meine Skills');
    expect(getPageHelp('/admin/skills/example').title).toBe('Skill-Details');
    expect(getPageHelp('/admin/evals').purpose).toContain('Varianten');
    expect(getPageHelp('/login').title).toBe('Anmelden');
    expect(getPageHelp('/unknown').title).toBe('Seite nicht gefunden');
  });

  it('opens a labelled dialog and restores focus from its visible close button', async () => {
    const showModal = jest.fn(function (this: HTMLDialogElement) {
      this.open = true;
    });
    const close = jest.fn(function (this: HTMLDialogElement) {
      this.open = false;
      this.dispatchEvent(new Event('close'));
    });
    Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
      configurable: true,
      value: showModal,
    });
    Object.defineProperty(HTMLDialogElement.prototype, 'close', {
      configurable: true,
      value: close,
    });
    await TestBed.configureTestingModule({
      imports: [PageHelpButtonComponent],
      providers: [{ provide: Router, useValue: { url: '/admin/my-skills' } }],
    }).compileComponents();
    const fixture = TestBed.createComponent(PageHelpButtonComponent);
    fixture.detectChanges();

    const trigger = fixture.nativeElement.querySelector(
      '.help-button',
    ) as HTMLButtonElement;
    trigger.focus();
    trigger.click();
    fixture.detectChanges();

    const dialog = fixture.nativeElement.querySelector(
      'dialog',
    ) as HTMLDialogElement;
    expect(showModal).toHaveBeenCalled();
    expect(dialog.getAttribute('aria-labelledby')).toBe('help-title');
    expect(fixture.nativeElement.querySelector('h2')?.textContent).toContain(
      'Meine Skills',
    );
    (
      fixture.nativeElement.querySelector(
        '.help-dialog__close',
      ) as HTMLButtonElement
    ).click();
    fixture.detectChanges();
    expect(close).toHaveBeenCalled();
    expect(document.activeElement).toBe(trigger);
  });
});
