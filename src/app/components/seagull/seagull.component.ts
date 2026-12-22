import { afterNextRender, Component, signal } from '@angular/core';
import { isHolidaySeason } from '../../utils/holiday-season.util';

/**
 * The site's seagull mascot ("Galeb" means seagull), flapping its wings. Decorative: whoever
 * places it hides it from screen readers. It fills the width it is given. Over the
 * Christmas and New Year holidays it wears a Santa hat.
 */
@Component({
  selector: 'app-seagull',
  templateUrl: './seagull.component.html',
  styleUrl: './seagull.component.css'
})
export class SeagullComponent {
  readonly santaHat = signal(false);

  constructor() {
    // Decided in the browser from the visitor's date: prerendered pages are built ahead
    // of time, so a hat drawn there would follow the build day instead of today
    afterNextRender(() => this.santaHat.set(isHolidaySeason(new Date())));
  }
}
