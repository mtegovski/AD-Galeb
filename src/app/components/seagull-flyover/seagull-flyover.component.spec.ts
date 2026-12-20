import { TestBed } from '@angular/core/testing';
import { SeagullFlyoverComponent } from './seagull-flyover.component';
import { SeagullService } from '../../services/seagull.service';

async function render() {
  const fixture = TestBed.createComponent(SeagullFlyoverComponent);
  await fixture.whenStable();
  return fixture;
}

function birds(host: HTMLElement): NodeListOf<HTMLElement> {
  return host.querySelectorAll('.seagull-flight');
}

function crossingEnded(): AnimationEvent {
  return { animationName: '_ngcontent-ng-c1_seagull-cross' } as AnimationEvent;
}

describe('SeagullFlyoverComponent', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ imports: [SeagullFlyoverComponent] });
  });

  it('greets a first visit with one hidden-from-screen-readers seagull', async () => {
    const fixture = await render();

    const flying = birds(fixture.nativeElement);
    expect(flying.length).toBe(1);
    expect(flying[0].getAttribute('aria-hidden')).toBe('true');
  });

  it('shows three seagulls when the flock is called', async () => {
    localStorage.setItem('galeb.seagullSeen', '1');
    const fixture = await render();
    for (let i = 0; i < 5; i++) TestBed.inject(SeagullService).tapLogo(1000 + i * 100);
    await fixture.whenStable();

    expect(birds(fixture.nativeElement).length).toBe(3);
  });

  it('lands once every crossing has ended, not when a wingbeat ends', async () => {
    localStorage.setItem('galeb.seagullSeen', '1');
    const fixture = await render();
    const service = TestBed.inject(SeagullService);
    for (let i = 0; i < 5; i++) service.tapLogo(1000 + i * 100);
    await fixture.whenStable();
    const component = fixture.componentInstance;

    component.crossed({ animationName: '_ngcontent-ng-c1_seagull-flap' } as AnimationEvent);
    component.crossed(crossingEnded());
    component.crossed(crossingEnded());
    expect(service.flight()).toBe('flock');

    component.crossed(crossingEnded());
    await fixture.whenStable();
    expect(service.flight()).toBeNull();
    expect(birds(fixture.nativeElement).length).toBe(0);
  });
});
