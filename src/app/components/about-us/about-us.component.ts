import {
  afterNextRender,
  Component,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';

/** "Galeb Ohridski" by Broz & Marama, a song about Galeb nobody asked them to write */
const SONG_VIDEO_ID = 'Q1nWKcEQ8Fw';

@Component({
  selector: 'app-about-us.component',
  templateUrl: './about-us.component.html',
  styles: `
    /* The closing line about the song, written by hand */
    .song-note {
      font-family: 'Caveat', cursive;
      font-weight: 600;
      line-height: 1.15;
      text-wrap: balance;
      rotate: -2deg;
      transform-origin: left center;
    }
  `,
})
export class AboutUsComponent {
  private readonly injector = inject(Injector);

  readonly songThumbnail = `https://i.ytimg.com/vi_webp/${SONG_VIDEO_ID}/sddefault.webp`;
  readonly songThumbnailLarge = `https://i.ytimg.com/vi_webp/${SONG_VIDEO_ID}/maxresdefault.webp`;
  readonly songWatchUrl = `https://www.youtube.com/watch?v=${SONG_VIDEO_ID}`;

  // The YouTube player loads only after the visitor presses play: until then the page
  // makes no requests to YouTube except the cover image, and sets no YouTube cookies.
  readonly songEmbedUrl = inject(DomSanitizer).bypassSecurityTrustResourceUrl(
    `https://www.youtube-nocookie.com/embed/${SONG_VIDEO_ID}?autoplay=1&rel=0`,
  );
  readonly songPlaying = signal(false);
  private readonly songPlayer = viewChild<ElementRef<HTMLIFrameElement>>('songPlayer');

  /** Swaps the cover for the player, and moves focus to it since the play button is gone */
  playSong(): void {
    this.songPlaying.set(true);
    afterNextRender(() => this.songPlayer()?.nativeElement.focus(), { injector: this.injector });
  }
}
