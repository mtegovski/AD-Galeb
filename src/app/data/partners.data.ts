/**
 * Partners and clients shown on the Partners page (/partners).
 *
 * To add one, append an entry to the matching list:
 * - `name`: the company name, shown as written (it is not translated)
 * - `logo`: optional, a file in src/assets (e.g. 'assets/partners/obilet.webp').
 *   Without a logo the card shows the name's initials instead.
 * - `url`: optional, the company's website
 * - `description`: optional, partners only; use $localize so it can be translated
 */
export interface Partner {
  name: string;
  logo?: string;
  url?: string;
  description?: string;
}

/** Companies Galeb works with to run its service */
export const PARTNERS: Partner[] = [
  {
    name: 'Obilet',
    url: 'https://galeb.obilet.mk/',
    description: $localize`:@@partnerObiletDescription:Официјален партнер за онлајн продажба на билети.`,
  },
];

/** Companies and organizations that travel with Galeb */
export const CLIENTS: Partner[] = [
  // { name: 'Company name', logo: 'assets/partners/company.webp', url: 'https://example.com' },
];
