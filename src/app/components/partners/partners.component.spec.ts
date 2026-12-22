import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PartnersComponent } from './partners.component';

describe('PartnersComponent', () => {
  it('lists Lychnid Coffee Society among the clients, with its logo', async () => {
    TestBed.configureTestingModule({ imports: [PartnersComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(PartnersComponent);
    await fixture.whenStable();
    const clients = (fixture.nativeElement as HTMLElement).querySelector('section[aria-labelledby="clients-title"]')!;
    const tile = [...clients.querySelectorAll('li')].find(li => li.textContent?.includes('Lychnid Coffee Society'));

    expect(tile?.querySelector('img')?.getAttribute('src')).toContain('assets/partners/lychnid-coffee-society.png');
  });

  it('has no separate panel for supported organizations', async () => {
    TestBed.configureTestingModule({ imports: [PartnersComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(PartnersComponent);
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).querySelector('#supported-title')).toBeNull();
  });
});
