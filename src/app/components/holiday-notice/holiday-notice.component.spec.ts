import {TestBed} from '@angular/core/testing';
import {HOLIDAY_CANCELLATIONS} from '../../data/holiday-cancellations.data';
import {HolidayNoticeComponent, remainingDays} from './holiday-notice.component';

const datesLeft = (now: string) => remainingDays(HOLIDAY_CANCELLATIONS, new Date(now)).map(day => day.date);

describe('HolidayNoticeComponent', () => {
  afterEach(() => vi.useRealTimers());

  function render(now: string): HTMLElement {
    vi.useFakeTimers({toFake: ['Date'], now: new Date(now)});
    const fixture = TestBed.createComponent(HolidayNoticeComponent);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('lists every cancelled departure before the holidays', () => {
    const page = render('2026-12-28T12:00:00+01:00');

    expect(page.querySelectorAll('h2').length).toBe(5);
    expect(page.querySelectorAll('li').length).toBe(19);
  });

  it('drops a day at midnight in Macedonia', () => {
    expect(datesLeft('2026-12-31T23:59:00+01:00')[0]).toBe('2026-12-31');
    expect(datesLeft('2027-01-01T00:00:00+01:00')[0]).toBe('2027-01-01');
  });

  it('disappears after 7 January', () => {
    expect(render('2027-01-07T23:59:00+01:00').querySelector('section')).not.toBeNull();
    TestBed.resetTestingModule();
    expect(render('2027-01-08T00:00:00+01:00').querySelector('section')).toBeNull();
  });
});
