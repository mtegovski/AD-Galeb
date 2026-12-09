/** Settings of the live site (galeb.mk); `ng build -c development` uses environment.development.ts */
export const environment = {
  /** The booking API (backend/) */
  apiBaseUrl: 'https://api.galeb.mk',
  /**
   * Cloudflare Turnstile site key for galeb.mk (its secret key is on the API server).
   * Required before online booking goes live: without it every order is refused (CAPTCHA_FAILED).
   */
  turnstileSiteKey: '',
};
