import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PartnersComponent } from './partners.component';

describe('PartnersComponent', () => {
  it('shows the organizations Galeb supports in their own panel', async () => {
    TestBed.configureTestingModule({ imports: [PartnersComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(PartnersComponent);
    await fixture.whenStable();
    const panel = (fixture.nativeElement as HTMLElement).querySelector('section[aria-labelledby="supported-title"]');

    expect(panel?.querySelector('h2')?.textContent).toContain('Поддржуваме');
    expect(panel?.textContent).toContain('Lychnid Coffee Society');
    expect(panel?.querySelector('img')?.getAttribute('src')).toContain('assets/partners/lychnid-coffee-society.png');
  });
});
