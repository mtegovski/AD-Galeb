import {Component, inject} from '@angular/core';
import {RouterLink} from '@angular/router';
import {AnalyticsService} from '../../services/analytics.service';

@Component({
  selector: 'app-site-footer',
  imports: [RouterLink],
  templateUrl: './site-footer.component.html'
})
export class SiteFooterComponent {
  protected readonly analytics = inject(AnalyticsService);
  currentYear = new Date().getFullYear();
}
