import { Component } from '@angular/core';
import { NgOptimizedImage, NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { CLIENTS, Logo, Partner, PARTNERS, SUPPORTED } from '../../data/partners.data';

/** The space a logo may take, in CSS pixels, and the area it aims for */
interface LogoBox {
  maxWidth: number;
  maxHeight: number;
  area: number;
}

/** Partner rows have a small logo column next to the text */
const PARTNER_LOGO_BOX: LogoBox = { maxWidth: 80, maxHeight: 48, area: 2500 };

/** Client tiles: a square logo comes out about 75×75, a wide wordmark about 150 wide */
const CLIENT_LOGO_BOX: LogoBox = { maxWidth: 150, maxHeight: 80, area: 5600 };

type ShownPartner = Partner & { logoWidth?: number };

@Component({
  selector: 'app-partners',
  imports: [NgOptimizedImage, NgTemplateOutlet, RouterLink],
  templateUrl: './partners.component.html',
})
export class PartnersComponent {
  readonly partners = PARTNERS.map(partner => withLogoWidth(partner, PARTNER_LOGO_BOX));
  readonly clients = CLIENTS.map(client => withLogoWidth(client, CLIENT_LOGO_BOX));
  /** Shown in the same tiles as the clients */
  readonly supported = SUPPORTED.map(organization => withLogoWidth(organization, CLIENT_LOGO_BOX));

  /** Up to two initials, shown in place of a missing logo */
  initials(name: string): string {
    return name
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map(word => word[0].toUpperCase())
      .join('');
  }

  /** The address a partner link leads to (e.g. "galeb.obilet.mk"), used as the link text */
  hostname(url: string): string {
    return new URL(url).hostname.replace(/^www\./, '');
  }
}

function withLogoWidth(partner: Partner, box: LogoBox): ShownPartner {
  return partner.logo ? { ...partner, logoWidth: logoWidth(partner.logo, box) } : partner;
}

/**
 * The width to show a logo at, so logos of different shapes look about equally big.
 * In one fixed box a tall crest fills the height and looks heavy, while a long wordmark
 * fills the width and looks tiny. Giving each logo roughly the same area, within the
 * box, balances them. The height follows from the width, because the image keeps its shape.
 */
function logoWidth(logo: Logo, box: LogoBox): number {
  const ratio = logo.width / logo.height;
  const height = Math.min(box.maxHeight, Math.sqrt(box.area / ratio), box.maxWidth / ratio);
  return Math.round(height * ratio);
}
