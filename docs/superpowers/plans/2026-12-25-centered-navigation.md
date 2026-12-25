# Centered Primary Navigation Implementation Plan
> **For agentic workers:** use superpowers:executing-plans and test-driven-development.
**Goal:** Implement the approved centered four-destination navigation with continuous selection and directional arrivals.
**Architecture:** Share one typed route-to-tab mapping between desktop, mobile and route motion. CSS positions one sliding highlight in an equal-column navigation grid; no outgoing private DOM snapshots.
**Tech stack:** Vue 3, TypeScript, CSS; no dependency.
**Spec:** docs/superpowers/specs/2026-12-25-centered-navigation-design.md
## Steps
- [ ] Add failing tests for four exact ordered destinations, route grouping and direction; test center layout, logo only, and mobile order.
- [ ] Implement primaryNavigation.ts and use the same tab definitions in ProductionApp.vue; secondary destinations remain in More. Calendar icon and CSS equal columns, balanced header, reduced-motion support.
- [ ] Run frontend checks, verify real clickable cover and all four sections on the local example browser; confirm mobile width and selection if browser viewport is available.
- [ ] Push only changed files to develop, retain formal deployment unchanged; monitor GitHub CI.
