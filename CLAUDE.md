# CLAUDE.md

## Design skills

This project ships UI/UX skills in `.claude/skills/`. Use them whenever a task changes how the site looks, feels, or is interacted with:

- **frontend-design** (Anthropic): before building a new page or component, or reshaping an existing one. Sets the aesthetic direction, typography, and layout so the result doesn't look templated.
- **ui-ux-pro-max**: while implementing UI. Look up palettes, font pairings, UX rules, and Angular-specific guidance (`--stack angular`) instead of guessing.
- **web-design-guidelines** (Vercel): after UI changes, to review the touched files for accessibility, focus, forms, motion, and typography issues before calling the work done.

Typical flow for UI work: frontend-design (direction), then ui-ux-pro-max (implementation details), then web-design-guidelines (review).

Skills are managed with `npx skills` and pinned in `skills-lock.json`. They are installed with `--copy` rather than as symlinks, because symlinks don't survive Windows checkouts (`core.symlinks=false`). Keep using `--copy` when adding or updating skills.

Test should not be run automatically by the agent, only when strictly told to.
