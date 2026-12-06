import { Component } from '@angular/core';
import { NgOptimizedImage, NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { CLIENTS, PARTNERS } from '../../data/partners.data';

@Component({
  selector: 'app-partners',
  imports: [NgOptimizedImage, NgTemplateOutlet, RouterLink],
  templateUrl: './partners.component.html',
})
export class PartnersComponent {
  readonly partners = PARTNERS;
  readonly clients = CLIENTS;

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
