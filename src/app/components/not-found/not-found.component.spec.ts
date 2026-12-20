import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NotFoundComponent } from './not-found.component';

describe('NotFoundComponent', () => {
  it('has a lost seagull that screen readers skip, and keeps the way back', async () => {
    TestBed.configureTestingModule({ imports: [NotFoundComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(NotFoundComponent);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('.lost-seagull')?.getAttribute('aria-hidden')).toBe('true');
    expect(page.querySelector('.lost-seagull app-seagull svg')).toBeTruthy();
    expect(page.textContent).toContain('Понекогаш и галебите се губат.');
    expect(page.querySelector('h1')?.textContent).toContain('Оваа страница не постои');
    expect(page.querySelector('a[href="/trips"]')).toBeTruthy();
  });
});
