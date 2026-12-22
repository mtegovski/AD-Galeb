# Seagull easter eggs: lost seagull on 404, logo taps call a flock

Follows `2026-12-19-seagull-flyover-design.md`. The user wants the site "a bit funny,
interactive with the people", and picked these two ideas. Both stay out of the way of
searching and booking, and respect `prefers-reduced-motion`.

## 1. Lost seagull on the "page not found" page
- Above the existing heading, a seagull flies to the far end of the card, turns around with a
  small "?" popping up, comes back to the middle and glides there with the "?": it is lost too.
- All of its motion ends within 5 seconds (WCAG 2.2.2: longer automatic motion beside content
  would need a pause control), wings included.
- A short line above the heading: mk "Понекогаш и галебите се губат.", en "Even seagulls
  get lost sometimes.", sr "Понекад се и галебови изгубе." (Our wording; easy to change.)
- Heading, text, timetable button and page links stay unchanged. Bird is `aria-hidden`.
- With reduced motion it shows the final pose straight away.

## 2. Tap the logo five times to call the seagulls
- Five clicks/taps on the header logo within 3 seconds send a flock of three seagulls
  across the screen, the same flight as the first-visit one, slightly staggered and sized.
- Works any number of times, regardless of the first-visit flag. Not with reduced motion.
- The logo keeps working as the home link.

## Approaches
- Shared bird: the SVG and wingbeat move into one `app-seagull` component used by the flyover
  and the 404 page (chosen), rather than copying the drawing.
- Flight state lives in a root `SeagullService` (first-visit greeting, logo tap counting,
  landing), so the header and the flyover don't need to know about each other (chosen),
  rather than an event passed up through the app shell.
- 404 wandering uses compositor-only `translate`/`scale` with container query units for the
  width, not `offset-path`, whose auto-rotation would turn the bird upside down on the way back.
