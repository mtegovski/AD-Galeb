import { Component, inject, signal } from '@angular/core';
import { LocationStrategy } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { SeagullComponent } from '../seagull/seagull.component';

/** How long the lost seagull takes to fly off home; matches lost-fly-home in the CSS */
const FLY_HOME_MS = 800;

/** Shown for any address that is not a page of the site; kept out of search results (route data noindex) */
@Component({
  selector: 'app-not-found',
  imports: [RouterLink, SeagullComponent],
  templateUrl: './not-found.component.html',
  styleUrl: './not-found.component.css',
})
export class NotFoundComponent {
  private router = inject(Router);

  /** The home page's address in this language (e.g. /mk/), so the seagull is a real link */
  readonly homeHref = inject(LocationStrategy).prepareExternalUrl('/');
  /** The seagull was clicked and is flying home */
  readonly homebound = signal(false);

  /** The lost seagull flies off, then the home page opens; without motion it opens at once */
  flyHome(event: MouseEvent): void {
    // Ctrl/Cmd/Shift-clicks and middle clicks open the home page in a new tab or window as usual
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    if (this.homebound()) return;

    this.homebound.set(true);
    const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    setTimeout(() => this.router.navigateByUrl('/'), reducedMotion ? 0 : FLY_HOME_MS);
  }
}
