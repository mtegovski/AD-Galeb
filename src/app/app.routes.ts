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
  // Prerendered as /<locale>/404/, which Apache serves for unknown addresses (src/root/.htaccess)
  { path: '404', ...notFoundPage },
  { path: '**', ...notFoundPage },
];
