import { Routes } from '@angular/router';
import { LandingPageComponent } from './components/landing-page/landing-page.component';
import { SeoRouteData } from './services/seo.service';

const notFoundPage = {
  title: $localize`:@@pageTitleNotFound:Страницата не постои | АД Галеб`,
  data: { noindex: true } satisfies SeoRouteData,
  loadComponent: () =>
    import('./components/not-found/not-found.component')
      .then(m => m.NotFoundComponent),
};

export const routes: Routes = [
  {
    path: '',
    component: LandingPageComponent,
    title: $localize`:@@pageTitleHome:АД Галеб - Охрид`,
    data: {
      description: $localize`:@@pageDescriptionHome:АД Галеб од Охрид: автобуски линии низ Македонија и до Србија од 1947 година. Возен ред, цени и онлајн резервација на билети.`,
    } satisfies SeoRouteData,
  },
  { path: 'home', redirectTo: '', pathMatch: 'full' },
  {
    path: 'trips',
    pathMatch: 'full',
    title: $localize`:@@pageTitleTrips:Релации и цени | АД Галеб`,
    data: {
      mode: 'intercity',
      description: $localize`:@@pageDescriptionTrips:Возен ред и цени на автобуските линии на АД Галеб: Охрид, Скопје, Битола, Кичево, Белград, Ниш и други градови. Пребарајте поаѓања и резервирајте билет.`,
    },
    loadComponent: () =>
      import('./components/trip-selector/trip-selector.component')
        .then(m => m.TripSelectorComponent),
  },
  {
    path: 'trips/local',
    title: $localize`:@@pageTitleLocalTrips:Локални релации | АД Галеб`,
    data: {
      mode: 'local',
      description: $localize`:@@pageDescriptionLocalTrips:Локални автобуски линии околу Охрид: Пештани, Лагадин, Елешец, Велгошти, Косел и други места. Возен ред и цени на билети.`,
    },
    loadComponent: () =>
      import('./components/trip-selector/trip-selector.component')
        .then(m => m.TripSelectorComponent),
  },
  // Old URL of the local routes page
  { path: 'trips-local', redirectTo: 'trips/local', pathMatch: 'full' },
  {
    path: 'about',
    title: $localize`:@@pageTitleAbout:За нас | АД Галеб`,
    data: {
      description: $localize`:@@pageDescriptionAbout:Историјата на АД Галеб, автобуски превозник од Охрид од 1947 година, и песната „Галеб Охридски“.`,
    } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/about-us/about-us.component')
        .then(m => m.AboutUsComponent),
  },
  {
    path: 'partners',
    title: $localize`:@@pageTitlePartners:Партнери | АД Галеб`,
    loadComponent: () =>
      import('./components/partners/partners.component')
        .then(m => m.PartnersComponent),
  },
  {
    path: 'contact',
    title: $localize`:@@pageTitleContact:Контакт | АД Галеб`,
    data: {
      description: $localize`:@@pageDescriptionContact:Контакт со АД Галеб во Охрид: Питу Гули 4, телефони +389 46 260 339 и +389 71 231 240, е-пошта info@galeb.mk и работно време.`,
    } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/contact/contact.component')
        .then(m => m.ContactComponent),
  },
  {
    path: 'faq',
    title: $localize`:@@pageTitleFaq:Најчесто поставувани прашања | АД Галеб`,
    data: {
      description: $localize`:@@pageDescriptionFaq:Одговори на најчестите прашања за патување со АД Галеб: купување билети преку Обилет, багаж, студентски билети, попусти за деца и постојки.`,
    } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/faq/faq.component')
        .then(m => m.FaqComponent),
  },
  // Rules for tickets bought online (drafts until the company approves them)
  {
    path: 'terms',
    title: $localize`:@@pageTitleTerms:Услови за продажба | АД Галеб`,
    data: {
      legal: 'terms',
      description: $localize`:@@pageDescriptionTerms:Услови за купување автобуски билети онлајн на galeb.mk: плаќање, билет со QR-код, студентски и детски билети.`,
    },
    loadComponent: () =>
      import('./components/legal-page/legal-page.component')
        .then(m => m.LegalPageComponent),
  },
  {
    path: 'refunds',
    title: $localize`:@@pageTitleRefunds:Враќање на пари | АД Галеб`,
    data: {
      legal: 'refunds',
      description: $localize`:@@pageDescriptionRefunds:Како се враќаат парите за автобуски билети купени онлајн на galeb.mk.`,
    },
    loadComponent: () =>
      import('./components/legal-page/legal-page.component')
        .then(m => m.LegalPageComponent),
  },
  {
    path: 'privacy',
    title: $localize`:@@pageTitlePrivacy:Приватност | АД Галеб`,
    data: {
      legal: 'privacy',
      description: $localize`:@@pageDescriptionPrivacy:Кои лични податоци ги собира АД Галеб при купување билети онлајн и што прави со нив.`,
    },
    loadComponent: () =>
      import('./components/legal-page/legal-page.component')
        .then(m => m.LegalPageComponent),
  },
  // Online booking of departures from Ohrid. Prerendered as empty shells: the order, departure or
  // ticket is in the query string and is loaded in the browser. Kept out of search results.
  {
    path: 'book',
    pathMatch: 'full',
    title: $localize`:@@pageTitleBook:Купете билет | АД Галеб`,
    data: { noindex: true } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/booking-checkout/booking-checkout.component')
        .then(m => m.BookingCheckoutComponent),
  },
  {
    path: 'book/result',
    title: $localize`:@@pageTitleBookResult:Плаќање | АД Галеб`,
    data: { noindex: true } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/booking-result/booking-result.component')
        .then(m => m.BookingResultComponent),
  },
  {
    path: 'ticket',
    title: $localize`:@@pageTitleTicket:Билет | АД Галеб`,
    data: { noindex: true } satisfies SeoRouteData,
    loadComponent: () =>
      import('./components/ticket-view/ticket-view.component')
        .then(m => m.TicketViewComponent),
  },
  // Prerendered as /<locale>/404/, which Apache serves for unknown addresses (src/root/.htaccess)
  { path: '404', ...notFoundPage },
  { path: '**', ...notFoundPage },
];
