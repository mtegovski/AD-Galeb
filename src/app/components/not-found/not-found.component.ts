import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

/** Shown for any address that is not a page of the site; kept out of search results (route data noindex) */
@Component({
  selector: 'app-not-found',
  imports: [RouterLink],
  templateUrl: './not-found.component.html',
})
export class NotFoundComponent {}
