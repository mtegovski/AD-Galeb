import { ApplicationConfig, inject, PLATFORM_ID, provideAppInitializer } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { provideClientHydration, withEventReplay, withI18nSupport } from '@angular/platform-browser';
import {provideRouter, withEnabledBlockingInitialNavigation, Router, withInMemoryScrolling} from '@angular/router';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideRouter(routes, withEnabledBlockingInitialNavigation(),
      withInMemoryScrolling({
        scrollPositionRestoration: 'top',
        anchorScrolling: 'enabled'
      })),

    // The pages are prerendered at build time; the browser takes over that HTML instead of redrawing it
    provideClientHydration(withEventReplay(), withI18nSupport()),

    provideAppInitializer(() => {
      if (!isPlatformBrowser(inject(PLATFORM_ID))) return;

      const saved = sessionStorage.getItem('postLocalePath');
      if (!saved) return;

      sessionStorage.removeItem('postLocalePath');

      const router = inject(Router);
      return router.navigateByUrl(saved);
    }),
  ],
};
