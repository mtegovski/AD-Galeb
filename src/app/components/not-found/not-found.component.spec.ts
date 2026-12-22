import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { NotFoundComponent } from './not-found.component';

describe('NotFoundComponent', () => {
  const realMatchMedia = window.matchMedia;

  async function render() {
    TestBed.configureTestingModule({ imports: [NotFoundComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(NotFoundComponent);
    await fixture.whenStable();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const page = fixture.nativeElement as HTMLElement;
    return { fixture, page, navigate, seagull: page.querySelector<HTMLAnchorElement>('a.lost-seagull-wander')! };
  }

  function click(link: HTMLElement, init: MouseEventInit = {}) {
    const event = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0, ...init });
    link.dispatchEvent(event);
    return event;
  }

  afterEach(() => {
    window.matchMedia = realMatchMedia;
    vi.useRealTimers();
  });

  it('has a lost seagull that links home, and keeps the other ways back', async () => {
    const { page, seagull } = await render();

    expect(seagull.getAttribute('href')).toBe('/');
    expect(seagull.getAttribute('aria-label')).toContain('почетната страница');
    expect(seagull.querySelector('app-seagull')?.getAttribute('aria-hidden')).toBe('true');
    expect(page.textContent).toContain('Понекогаш и галебите се губат. Кликнете на галебот за да го вратите дома.');
    expect(page.querySelector('h1')?.textContent).toContain('Оваа страница не постои');
    expect(page.querySelector('a[href="/trips"]')).toBeTruthy();
  });

  it('flies the seagull home before opening the home page', async () => {
    const { fixture, seagull, navigate } = await render();
    vi.useFakeTimers();

    const event = click(seagull);
    fixture.detectChanges();

    expect(event.defaultPrevented).toBe(true);
    expect(seagull.classList).toContain('homebound');
    expect(seagull.textContent).toContain('!');
    vi.advanceTimersByTime(799);
    expect(navigate).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(navigate).toHaveBeenCalledWith('/');
  });

  it('goes home at once with reduced motion', async () => {
    window.matchMedia = ((query: string) =>
      ({ ...realMatchMedia(query), matches: query.includes('reduce') })) as typeof window.matchMedia;
    const { seagull, navigate } = await render();
    vi.useFakeTimers();

    click(seagull);
    vi.advanceTimersByTime(0);

    expect(navigate).toHaveBeenCalledWith('/');
  });

  it('leaves Ctrl/Cmd-clicks to the browser, to open the home page in a new tab', async () => {
    const { seagull, navigate } = await render();

    const event = click(seagull, { ctrlKey: true });

    expect(event.defaultPrevented).toBe(false);
    expect(navigate).not.toHaveBeenCalled();
  });
});
