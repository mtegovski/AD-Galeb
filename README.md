# AD Galeb website

This project was generated using [Angular CLI](https://github.com/angular/angular-cli) version 21.1.0.

## Development server

To start a local development server, run:

```bash
node serve-locales.mjs
```

Once the server is running, open your browser and navigate to `http://localhost:3000/`. The default view is for `mk` locale.

## Building

To build the project run:

```bash
npm run build
```

This will compile all locales and store the build artifacts in the `dist/ad-galeb/browser/` directory (one folder per locale). Every page is prerendered to static HTML (e.g. `mk/trips/index.html`), so search engines and link previews see the real content, with a not-found page at `<locale>/404/index.html`. It also copies `robots.txt`, `sitemap.xml` and `.htaccess` from `src/root/` to the site root: the `.htaccess` tells Apache how to serve the prerendered pages and to answer unknown addresses with a real 404. `node serve-locales.mjs` serves the build the same way locally. By default, the production build optimizes your application for performance and speed.
