/**
 * Partners, clients and supported organizations shown on the Partners page (/partners).
 *
 * To add one, append an entry to the matching list:
 * - `name`: the company name. A brand name written in Latin letters (Kostal, TUI) is the
 *   same in every language, so write it as is. A name in Cyrillic or one with a meaning
 *   (a club, a federation) differs per language: use $localize and add its English and
 *   Serbian forms to src/locale/messages.en.xlf and messages.sr.xlf.
 * - `logo`: optional, a file in src/assets/partners with its size in pixels
 *   (e.g. { src: 'assets/partners/company.png', width: 240, height: 80 }).
 *   Crop the file tightly to the logo; the page adds the spacing around it.
 *   Without a logo the card shows the name's initials instead.
 * - `url`: optional, the company's website
 * - `description`: optional, partners only; use $localize so it can be translated
 */
export interface Logo {
  src: string;
  /** The image file's width and height in pixels */
  width: number;
  height: number;
  /**
   * The image brings its own background (e.g. a coloured tile) and fills the logo
   * space edge to edge, instead of sitting on white at a balanced size. Make the file
   * the same shape as that space: 3:2 for partners.
   */
  fillsSpace?: boolean;
}

export interface Partner {
  name: string;
  logo?: Logo;
  url?: string;
  description?: string;
}

/** Companies Galeb works with to run its service */
export const PARTNERS: Partner[] = [
  {
    name: 'Obilet',
    logo: { src: 'assets/partners/obilet.png', width: 192, height: 128, fillsSpace: true },
    url: 'https://galeb.obilet.mk/',
    description: $localize`:@@partnerObiletDescription:Официјален партнер за онлајн продажба на билети.`,
  },
];

/** Companies and organizations that travel with Galeb, in the order the company listed them */
export const CLIENTS: Partner[] = [
  { name: 'Kostal', logo: { src: 'assets/partners/kostal.png', width: 205, height: 34 } },
  { name: 'Magna', logo: { src: 'assets/partners/magna.png', width: 214, height: 44 } },
  { name: 'Joyson Safety Systems', logo: { src: 'assets/partners/joyson-safety-systems.png', width: 148, height: 43 } },
  {
    name: $localize`:@@clientFfm:Фудбалска федерација на Македонија`,
    logo: { src: 'assets/partners/ffm.png', width: 134, height: 160 },
  },
  { name: 'Generalturist', logo: { src: 'assets/partners/generalturist.png', width: 320, height: 91 } },
  { name: $localize`:@@clientVisPoj:Вис Пој`, logo: { src: 'assets/partners/vis-poj.png', width: 202, height: 158 } },
  {
    name: $localize`:@@clientKomercijalnaBanka:Комерцијална банка`,
    logo: { src: 'assets/partners/komercijalna-banka.png', width: 320, height: 129 },
  },
  { name: 'KTM Voyage', logo: { src: 'assets/partners/ktm-voyage.png', width: 114, height: 129 } },
  { name: 'Elida', logo: { src: 'assets/partners/elida.png', width: 200, height: 155 } },
  { name: 'TUI', logo: { src: 'assets/partners/tui.png', width: 185, height: 89 } },
  { name: 'Integral', logo: { src: 'assets/partners/integral.png', width: 155, height: 46 } },
  { name: $localize`:@@clientGrkOhrid:ГРК Охрид`, logo: { src: 'assets/partners/grk-ohrid.png', width: 150, height: 160 } },
  { name: $localize`:@@clientGfkOhrid:ГФК Охрид`, logo: { src: 'assets/partners/gfk-ohrid.png', width: 121, height: 160 } },
  { name: $localize`:@@clientGkkOhrid:ГКК Охрид`, logo: { src: 'assets/partners/gkk-ohrid.png', width: 123, height: 160 } },
];

/** Organizations Galeb supports, that are neither partners nor clients; shown in their own panel */
export const SUPPORTED: Partner[] = [
  {
    name: 'Lychnid Coffee Society',
    logo: { src: 'assets/partners/lychnid-coffee-society.png', width: 185, height: 160 },
  },
];
