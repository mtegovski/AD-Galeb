import { TestBed } from '@angular/core/testing';
import { SeagullComponent } from './seagull.component';

async function renderOn(day: Date) {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(day);
  const fixture = TestBed.createComponent(SeagullComponent);
  await fixture.whenStable();
  return (fixture.nativeElement as HTMLElement).querySelector('svg .santa-hat');
}

describe('SeagullComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [SeagullComponent] }));
  afterEach(() => vi.useRealTimers());

  it('wears a Santa hat over the holidays', async () => {
    const hat = await renderOn(new Date(2026, 11, 22));

    expect(hat).toBeTruthy();
    expect(hat?.namespaceURI).toBe('http://www.w3.org/2000/svg');
  });

  it('goes bare-headed the rest of the year', async () => {
    expect(await renderOn(new Date(2027, 6, 1))).toBeNull();
  });
});
