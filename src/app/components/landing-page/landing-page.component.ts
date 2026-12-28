import { afterNextRender, Component, inject } from '@angular/core';
import { HeroSectionComponent } from '../hero-section/hero-section.component';
import { AboutSectionComponent } from '../about-section/about-section.component';
import { RoutesSectionComponent } from '../routes-section/routes-section.component';
import { WhyChooseSectionComponent } from '../why-choose-section/why-choose-section.component';
import { SeagullService } from '../../services/seagull.service';

@Component({
  selector: 'app-landing-page',
  imports: [
    HeroSectionComponent,
    AboutSectionComponent,
    RoutesSectionComponent,
    WhyChooseSectionComponent,
  ],
  templateUrl: './landing-page.component.html'
})
export class LandingPageComponent {
  constructor() {
    // A seagull crosses the screen each time the home page opens. The router builds this
    // page anew on every visit to it. Runs only in the browser, so the prerendered page has no bird.
    const seagulls = inject(SeagullService);
    afterNextRender(() => seagulls.greetHome());
  }
}
