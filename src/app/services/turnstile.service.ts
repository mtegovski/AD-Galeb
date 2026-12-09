import { DOCUMENT } from '@angular/common';
import { inject, Injectable } from '@angular/core';
import { environment } from '../../environments/environment';

interface TurnstileApi {
  render(element: HTMLElement, options: Record<string, unknown>): string;
  reset(widgetId: string): void;
  remove(widgetId: string): void;
}

declare global {
  interface Window {
    turnstile?: TurnstileApi;
  }
}

const SCRIPT_URL = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';

/**
 * Cloudflare Turnstile on the checkout, so bots can't fill departures with seat holds. Each token
 * is good for one order attempt: reset the widget after every refused one. Without a site key
 * (development) there's no widget and no token.
 */
@Injectable({ providedIn: 'root' })
export class TurnstileService {
  private readonly document = inject(DOCUMENT);
  private loading?: Promise<TurnstileApi>;

  readonly enabled = environment.turnstileSiteKey !== '';

  /**
   * Draws the widget into `element`.
   *
   * @param onToken called with a fresh token, and with null when it expires or fails
   * @returns the widget's id, for reset() and remove()
   */
  async render(element: HTMLElement, language: string, onToken: (token: string | null) => void): Promise<string> {
    const api = await this.load();
    return api.render(element, {
      sitekey: environment.turnstileSiteKey,
      language,
      appearance: 'interaction-only',
      callback: (token: string) => onToken(token),
      'expired-callback': () => onToken(null),
      'error-callback': () => onToken(null),
    });
  }

  reset(widgetId: string): void {
    window.turnstile?.reset(widgetId);
  }

  remove(widgetId: string): void {
    window.turnstile?.remove(widgetId);
  }

  private load(): Promise<TurnstileApi> {
    if (window.turnstile) return Promise.resolve(window.turnstile);
    this.loading ??= new Promise<TurnstileApi>((resolve, reject) => {
      const script = this.document.createElement('script');
      script.src = SCRIPT_URL;
      script.async = true;
      script.onload = () => (window.turnstile ? resolve(window.turnstile) : reject(new Error('Turnstile missing')));
      script.onerror = () => {
        this.loading = undefined;
        reject(new Error('Turnstile could not be loaded'));
      };
      this.document.head.appendChild(script);
    });
    return this.loading;
  }
}
