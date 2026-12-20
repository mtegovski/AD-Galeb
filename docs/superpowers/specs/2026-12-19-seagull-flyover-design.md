# Seagull flyover on the first visit

## Intent
"Galeb" means seagull. As a small, friendly joke on the name, a seagull flies across the
screen the first time someone opens the site. It is decoration only and must never get in
the way of finding a timetable.

## Goals
- A seagull glides across the top part of the screen, left to right, flapping, on a gentle
  wave, for about 3-4 seconds, then disappears.
- Only on the visitor's first opening of the site in that browser, on whatever page they land.
- Matches the brand: a simple white seagull outlined in the logo's dark blue (#01579b). A solid
  blue bird would disappear against the blue hero, while the outlined white one reads on the hero, on
  white pages and in dark mode, so no separate dark-mode colour is needed.

## Non-goals / anti-goals
- Not a loading screen or spinner: pages are prerendered, so content is ready at once and a
  splash would only delay the timetable search (and hurt page-speed scores).
- Must not block clicks or taps, shift layout, be read by screen readers, or repeat on every page.

## Approaches
1. **Quick flyover overlay (chosen).** Fixed, pointer-events-none overlay; the page works underneath.
2. Intro/spinner screen until load. Rejected: content is already prerendered, so it only adds delay.
3. Homepage-only flyover. Rejected: visitors landing on other pages from search would miss it.

The user left the choice to us ("whatever works best"); the flyover was our call.

## Design
- `SeagullFlyoverComponent` placed once in `app.html`. Renders nothing during prerendering;
  decides in the browser after first render.
- Shows only when: localStorage is usable, `galeb.seagullSeen` is not set, and
  `prefers-reduced-motion: reduce` does not match. Sets the key when it starts.
  If storage is unavailable it does not show (otherwise it would fly on every page load).
- Inline SVG, `aria-hidden`, CSS keyframes for the path across and the wing flap; removed
  from the DOM when the flight animation ends.
- Unit tests: shows on first visit and records it; stays hidden when already seen; stays
  hidden with reduced motion.
