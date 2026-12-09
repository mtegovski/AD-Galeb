import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

export type LegalPage = 'terms' | 'refunds' | 'privacy';

/**
 * Terms of sale, refund policy and privacy policy for online tickets (route data `legal`).
 * Drafts from what the booking system does: the company approves them before payments go live,
 * and adds its tax and registration numbers, refund deadlines and fees, and how long records are kept.
 */
@Component({
  selector: 'legal-page',
  imports: [RouterLink],
  templateUrl: './legal-page.component.html',
})
export class LegalPageComponent {
  readonly page: LegalPage = inject(ActivatedRoute).snapshot.data['legal'] ?? 'terms';
}
