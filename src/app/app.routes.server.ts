import { RenderMode, ServerRoute } from '@angular/ssr';

/**
 * Every page is prerendered to static HTML at build time, so search engines and link
 * previews get the real content instead of an empty shell. The site has no server code:
 * the output is plain files (see src/root/.htaccess for how Apache serves them).
 */
export const serverRoutes: ServerRoute[] = [
  { path: '**', renderMode: RenderMode.Prerender },
];
