import {formatDate} from '@angular/common';
import {Component, inject, LOCALE_ID} from '@angular/core';
import {CancelledDay, HOLIDAY_CANCELLATIONS} from '../../data/holiday-cancellations.data';
import {Locale} from '../../utils/languages.util';
import {translateCity} from '../../utils/trip-selector.util';
import {SeagullComponent} from '../seagull/seagull.component';

/** The cancelled days that are not over yet in Macedonia */
export function remainingDays(days: CancelledDay[], now: Date): CancelledDay[] {
  // en-CA writes dates as YYYY-MM-DD, so they compare as text
  const today = new Intl.DateTimeFormat('en-CA', {timeZone: 'Europe/Skopje'}).format(now);
  return days.filter(day => day.date >= today);
}

/** Banner listing the departures that do not run over the holidays. Gone once the last day has passed. */
@Component({
  selector: 'app-holiday-notice',
  imports: [SeagullComponent],
  templateUrl: './holiday-notice.component.html',
  styleUrl: './holiday-notice.component.css',
})
export class HolidayNoticeComponent {
  private readonly locale = inject(LOCALE_ID) as Locale;
  /** Serbian writes a full stop after the day number */
  private readonly dayFormat = this.locale === 'sr' ? 'd. MMMM' : 'd MMMM';

  readonly days = remainingDays(HOLIDAY_CANCELLATIONS, new Date()).map(({date, departures}) => ({
    date,
    // A no-break space keeps the day and its month on one line
    label: formatDate(date, this.dayFormat, this.locale).replace(' ', '\u00a0'),
    weekday: formatDate(date, 'EEEE', this.locale),
    departures: departures.map(({via, time}) => ({
      time,
      route: via.map(city => translateCity(city, this.locale)).join(' – '),
    })),
  }));
  readonly dates = this.days.map(day => day.label).join(', ');
}
