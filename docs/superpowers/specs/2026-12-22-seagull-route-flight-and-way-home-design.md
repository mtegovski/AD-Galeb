# Seagull flies the route, and the lost seagull's way home

Follows the earlier seagull designs. The user picked these two from a list of playful ideas.
Both answer something the visitor does, so neither moves on its own.

## 1. A seagull flies the route
- When a visitor opens a trip's stops in the timetable, a small seagull flies from the first
  stop to the last, pausing briefly at each stop like the bus, then fades out (at most about
  2.5 seconds). Opening the stops again flies it again.
- Phones (card layout): it follows the vertical timeline through the stop dots. Desktop
  (table layout): it skims along the top of the stop row, including onto a wrapped second line.
- Decorative: `aria-hidden`, no pointer events, nothing moves for reduce-motion visitors.
- Built as `app-route-flight`, placed next to the stop list. It measures the stops marked
  `data-flight-stop` (`="top"` to skim their top edge, otherwise their centre) and flies the
  shared `app-seagull` through them with the Web Animations API. Wears the Santa hat in season.

## 2. Help the lost seagull home
- The lost seagull on the page-not-found page becomes a link to the home page, with a hint
  under it: mk "Кликнете на галебот за да го вратите дома.", en "Click the seagull to take it
  home.", sr "Кликните на галеба да га вратите кући." (our wording)
- Clicking it: the "?" becomes "!", the bird turns to face home, flaps hard and flies up and
  away (0.8 s), then the home page opens. With reduce motion it goes home at once.
- A real link (`href` to the home page, label "Take the seagull home, to the home page"), so
  Enter works and modified clicks open a new tab as usual.
