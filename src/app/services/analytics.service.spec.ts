import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {AnalyticsService, withoutKeys} from './analytics.service';

describe('AnalyticsService purchases', () => {
  let events: unknown[][];

  beforeEach(() => {
    localStorage.clear();
    events = [];
    window.gtag = (...args: unknown[]) => events.push(args);
    TestBed.configureTestingModule({providers: [provideRouter([])]});
  });

  afterEach(() => delete window.gtag);

  const trip = {from: 'OHR', to: 'BEG', departureTime: '17:45'};

  it('counts a purchase once, in the browser that started it', () => {
    const analytics = TestBed.inject(AnalyticsService);
    analytics.beginCheckout('order-1', 2700, trip, [{type: 'adult', fare: 'one_way', price: 2700}]);
    analytics.purchase('order-1');
    analytics.purchase('order-1');

    const purchases = events.filter(e => e[1] === 'purchase');
    expect(purchases.length).toBe(1);
    expect(purchases[0][2]).toMatchObject({transaction_id: 'order-1', currency: 'MKD', value: 2700});
  });

  it('ignores orders this browser didn\'t start (the result page opened from the email)', () => {
    TestBed.inject(AnalyticsService).purchase('someone-elses-order');
    expect(events.some(e => e[1] === 'purchase')).toBe(false);
  });
});

describe('withoutKeys', () => {
  it('drops the ticket token and the order id from addresses sent to Analytics', () => {
    expect(withoutKeys('https://galeb.mk/mk/ticket?t=G1.abc.def')).toBe('https://galeb.mk/mk/ticket');
    expect(withoutKeys('https://galeb.mk/en/book/result?order=q3Z8&error=payment'))
      .toBe('https://galeb.mk/en/book/result?error=payment');
    expect(withoutKeys('https://galeb.mk/mk/book?run=R3-1745&to=BEG')).toBe('https://galeb.mk/mk/book?run=R3-1745&to=BEG');
  });
});
