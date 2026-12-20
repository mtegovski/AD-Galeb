import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SeagullComponent } from '../seagull/seagull.component';

/** Shown for any address that is not a page of the site; kept out of search results (route data noindex) */
@Component({
  selector: 'app-not-found',
  imports: [RouterLink, SeagullComponent],
  templateUrl: './not-found.component.html',
  styleUrl: './not-found.component.css',
})
export class NotFoundComponent {}
