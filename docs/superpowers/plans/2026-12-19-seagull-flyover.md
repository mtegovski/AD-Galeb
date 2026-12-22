# Seagull Flyover Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A seagull flies across the top of the screen once, on a visitor's first opening of the site.

**Architecture:** One standalone component in `app.html`. It renders nothing while prerendering; after
the first browser render it checks localStorage and reduced motion, and if it flies, it shows an
`aria-hidden`, pointer-events-none overlay driven by CSS keyframes that removes itself when done.

**Tech Stack:** Angular 22 (zoneless, signals), CSS keyframes, Vitest via `@angular/build:unit-test`.

**Spec:** `docs/superpowers/specs/2026-12-19-seagull-flyover-design.md`

## Global Constraints
- localStorage key: `galeb.seagullSeen` (value `'1'`), set when the flight starts.
- Never fly when `prefers-reduced-motion: reduce` matches or storage throws.
- Overlay: `position: fixed`, `pointer-events: none`, `aria-hidden="true"`, z-index above the sticky
  header (`z-50`) and below the skip link (`z-[100]`).
- Flight about 4 s, left to right, upper part of the viewport.

## Review Focus
- Storage throws (private mode / blocked): no flight, no error. Test: `stays grounded when storage is unavailable`.
- Prerendered HTML must not contain the bird: guarded by `afterNextRender` (runs only in the browser).
- Bird must vanish after the flight: removed on the flight's `animationend` (wing/bob animations ignored).
- Visible on the blue hero and on white/dark pages: white gull with a dark-blue outline (refines "logo blue" in the spec).
- Small phones: size uses `clamp()` so it stays small.

---

### Task 1: SeagullFlyoverComponent

**Files:**
- Create: `src/app/components/seagull-flyover/seagull-flyover.component.ts`, `.html`, `.css`
- Create: `src/app/components/seagull-flyover/seagull-flyover.component.spec.ts`
- Modify: `src/app/app.ts` (imports), `src/app/app.html` (place `<app-seagull-flyover />` before the skip link's wrapper content end)

**Interfaces:**
- Produces: `SeagullFlyoverComponent` (selector `app-seagull-flyover`), `readonly flying: Signal<boolean>`,
  `land(event: AnimationEvent): void`.

- [ ] **Step 1: Write the failing tests** — `flies on the first visit and remembers it` (flying true,
  storage `'1'`); `stays grounded on a repeat visit`; `stays grounded with reduced motion`;
  `stays grounded when storage is unavailable`; `lands when the flight animation ends`.
- [ ] **Step 2: Run** `npx ng test --watch=false` — Expected: FAIL (component missing).
- [ ] **Step 3: Implement** the component, SVG and keyframes; add it to `App`.
- [ ] **Step 4: Run** `npx ng test --watch=false` and `npx ng build` — Expected: all pass, build succeeds.
- [ ] **Step 5: Check in a browser** with `npm start`: flies once, gone on reload.
