---
name: "MotoCare — Monochrome Bento Telemetry"
description: "Dark-mode-only monochrome utilitarian design system with bento-grid layouts and subtle tonal gradients for MotoCare."
---

## Overview

MotoCare is a dark-mode-only, monochrome utilitarian mobile design system engineered for motorcycle riders and commuters. Built around a modular bento-grid architecture, it pairs deep charcoal surfaces (`#131313`, `#1F1F1F`, `#2A2A2A`) with subtle tonal gradients and crisp pure-white (`#FFFFFF`) primary accents for zero-distraction telemetry legibility.

## Colors

The palette is strictly monochrome and dark-mode-only. Hierarchy and status are conveyed through luminance contrast, subtle surface gradients, crisp borders, and iconography rather than hue.

- **Obsidian Surface (`#131313`) & Elevated Bento Tiles (`#1F1F1F` / `#2A2A2A`):** Deep neutral canvas and stepped bento containers, accented with subtle directional gradients (`from-dark-surface-container-high to-dark-surface-container-low`).
- **Pure White Primary (`#FFFFFF`):** Reserved for primary CTAs ("Start Ride", "Save Record"), active navigation states, and active GPS route polylines. Paired with dark ink (`#1B1B1B`) on solid fills.
- **Monochrome Status Roles (`safe`, `warning`, `error`):** Differentiated by tonal contrast, container fill, and paired Material Symbols icons (`check_circle`, `schedule`, `warning`).

```yaml
colors:
  dark:
    primary: "#FFFFFF"
    on-primary: "#1B1B1B"
    primary-container: "#D4D4D4"
    on-primary-container: "#000000"
    secondary: "#C6C6C6"
    on-secondary: "#1B1B1B"
    secondary-container: "#474747"
    on-secondary-container: "#E2E2E2"
    surface: "#131313"
    surface-container-low: "#1B1B1B"
    surface-container: "#1F1F1F"
    surface-container-high: "#2A2A2A"
    surface-container-highest: "#353535"
    on-surface: "#E2E2E2"
    on-surface-variant: "#C6C6C6"
    outline: "#919191"
    outline-variant: "#474747"
    safe: "#E2E2E2"
    on-safe: "#1B1B1B"
    safe-container: "#2A2A2A"
    on-safe-container: "#E2E2E2"
    warning: "#ABABAB"
    on-warning: "#1B1B1B"
    warning-container: "#353535"
    on-warning-container: "#F1F1F1"
    error: "#FFFFFF"
    on-error: "#1B1B1B"
    error-container: "#474747"
    on-error-container: "#FFFFFF"
```

## Typography

**Plus Jakarta Sans** drives headlines, odometer readouts, and navigation labels with crisp geometric precision. **Rubik** handles body copy, form labels, and metadata, while **Spline Sans Mono** supports technical codes, license plates, and XML/sync timestamps. All odometer, distance, speed, duration, and IDR currency figures MUST apply `tabular-nums` (`font-variant-numeric: tabular-nums`).

```yaml
typography:
  display-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 40px
    fontWeight: 800
    lineHeight: 44px
    letterSpacing: -1px
  display-lg-mobile:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 32px
    fontWeight: 800
    lineHeight: 36px
    letterSpacing: -0.75px
  headline-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.5px
  headline-lg-mobile:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 22px
    fontWeight: 700
    lineHeight: 28px
    letterSpacing: -0.25px
  title-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 18px
    fontWeight: 700
    lineHeight: 24px
    letterSpacing: -0.1px
  title-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 15px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0px
  body-md:
    fontFamily: "Rubik"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Rubik"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.1px
  label-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 14px
    fontWeight: 700
    lineHeight: 18px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 14px
    letterSpacing: 0.3px
  mono-sm:
    fontFamily: "Spline Sans Mono"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Mobile-first **bento-grid** layout targeting a `390x844px` dark-mode viewport. Screens use `16px` horizontal page padding, `12px` bento grid gaps (`gap-card-gap`), and `16px` internal tile padding. Persistent bottom navigation anchors the 4 primary destinations with `96px` bottom content clearance.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  card-gap: 12px
  page-margin: 16px
  gutter-lg: 20px
  gutter-xl: 24px
  section: 32px
```

## Elevation & Depth

Hierarchy relies on monochrome tonal stepping (`#131313` canvas → `#1F1F1F` bento tiles → `#2A2A2A` / `#353535` elevated controls) paired with subtle directional gradients (`from-dark-surface-container-high via-dark-surface-container to-dark-surface-container-low`) and crisp `1px` `outline-variant` borders (`#474747`).

## Shapes

Utilitarian bento geometry: `16px` (`rounded-lg`) for all bento tiles, telemetry sheets, and modals; `12px` (`rounded-md`) for inputs, buttons, and inner containers; `9999px` (`rounded-full`) for status pills, progress tracks, and the circular GPS Start/Stop trigger.

```yaml
rounded:
  sm: 4px
  DEFAULT: 8px
  md: 12px
  lg: 16px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Mechanical and immediate. Button presses and tab switches complete in `100ms` (`ease-out`); bottom sheets and post-ride modals enter in `220ms` (`cubic-bezier(0.2, 0, 0, 1)`). Respect `prefers-reduced-motion` and animate only `transform`, `opacity`, and color.

```yaml
motion:
  state-change:
    duration: 100ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Direct, practical, rider-to-rider. Clear telemetry and actionable maintenance alerts without filler.
- **Capitalisation:** Sentence case for headings, descriptions, and list items; concise Title Case for navigation tabs and primary action buttons ("Start Ride", "Log Service", "Save Record").
- **Numbers, dates, and units:** Use `km` and `km/h` with comma thousands separators (`12,450.5 km`), `HH:MM:SS` for ride duration, and `Rp` for Indonesian Rupiah currency (`Rp 85,000`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Bottom Nav** → `@components/bottom-nav.html` — `bottom-nav-default`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Input Field** → `@components/input-field.html` — `input-field-text`, `input-field-icon`
