import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { SiteHeaderComponent } from './site-header.component';
import { SeagullService } from '../../services/seagull.service';

describe('SiteHeaderComponent', () => {
  it('calls the seagulls when the logo is tapped five times', async () => {
    TestBed.configureTestingModule({ imports: [SiteHeaderComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(SiteHeaderComponent);
    await fixture.whenStable();
    const logo = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>('a.site-logo')!;
    const seagulls = TestBed.inject(SeagullService);

    for (let i = 0; i < 4; i++) logo.click();
    expect(seagulls.flight()).toBeNull();

    logo.click();
    expect(seagulls.flight()).toBe('flock');
  });
});
