import { TestBed } from '@angular/core/testing';
import { LandingPageComponent } from './landing-page.component';
import { SeagullService } from '../../services/seagull.service';

describe('LandingPageComponent', () => {
  beforeEach(() => {
    localStorage.clear();
    // Only the greeting is under test here, not the page's sections
    TestBed.configureTestingModule({ imports: [LandingPageComponent] })
      .overrideComponent(LandingPageComponent, { set: { imports: [], template: '' } });
  });

  it('sends a seagull across the screen each time it opens, even on a repeat visit', async () => {
    localStorage.setItem('galeb.seagullSeen', '1');
    const fixture = TestBed.createComponent(LandingPageComponent);
    await fixture.whenStable();

    expect(TestBed.inject(SeagullService).flight()).toBe('solo');
  });
});
