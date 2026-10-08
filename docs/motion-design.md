# Quiet material and motion

The archive remains a Java 21 / Spring Boot / Thymeleaf application. This pass changes presentation, not data ownership, persistence, CSRF, forms, or navigation semantics.

## Direction

An open book, with the user's stages as its chapters. The existing drawn landscape stays the home page's single illustration. The palette keeps paper (`#f6f5f1`), a near-white page (`#fffefa`), blue ink (`#20384a`), softened ink (`#3f5360`), readable secondary text (`#59645d`), and a quiet green interaction accent (`#3f665e`). The headline no longer needs a separately colored word or duplicate English section headings.

System CJK serif faces carry chapter and experience titles; system sans-serif carries the working interface. No fonts or assets are fetched from another host. Main body text and writing fields are at least 16px; controls use 14px and secondary captions 12px. Text is left aligned, reading passages are bounded to 70ch, and real stage order retains chapter numbers. Navigation no longer has decorative sequence numbers.

Controls and navigation have 44px minimum targets. At narrow widths, the overview becomes two columns, form field pairs stack, and decorative hero art yields space to the user's words. The navigation stays in normal document flow on small screens, so it cannot cover a focused field. Native page scrolling, pinch zoom, keyboard focus and links are preserved.

## Motion contract

- Home has one 320ms arrival: 6px of vertical movement and opacity from 0.9 to 1. Content is never initially hidden. There are no staggered section reveals, scroll observers, loops or autoplay media.
- Press feedback is a 0.98 scale. Fine-pointer hover adds at most 2px of lift. Touch devices do not depend on hover to reveal an action.
- Browsers supporting cross-document View Transitions can use a 160ms native page dissolve, with a stable named navigation surface. This is a CSS enhancement, not a client-side router. There is no fetch interception, click interception, history replacement, animation promise, or wait before submission.
- Motion is opt-in through `prefers-reduced-motion: no-preference`. Reduced motion disables transitions, entrance/press transforms, named snapshots and cross-document transitions. Unsupported browsers keep the normal page load.
- The sidebar starts with an opaque readable surface. A small `backdrop-filter` is added only when supported; `prefers-reduced-transparency: reduce` restores the opaque material. Contrast does not depend on the blur.

The existing JavaScript is unchanged. Drafts remain only in the document; native leave warnings, page-cache return handling, photo checks, server validation, CSRF and idempotency protections are retained. There is no new persistent browser state or runtime dependency.

## Checks

`mvn -B -ntp verify` runs 43 Java tests, including four style contracts. The style contracts first failed against the previous stylesheet and then passed. They check explicit motion opt-in, reduced-motion overrides, readable shared size tokens, and the absence of hidden-content reveal gates. These source contracts are not a substitute for computed-style/browser acceptance.

`node --test src/test/js/*.test.cjs` runs ten dependency-free behavior tests against the shipped script. They cover dirty drafts, token/version changes, native submission, back/forward restoration, cancelled confirmation, stage/date controls and photo selection. Node is used only for this additional development/CI check; it is not needed to run or build the Java site.

Independent browser screenshots use the actual packaged JAR and synthetic content. Native browser limitations and final screenshot results are recorded separately in `verification.md`; do not infer mobile, reduced-motion or JavaScript-disabled runtime acceptance from a desktop screenshot.

## Guidance

The approach follows [Apple's motion guidance](https://developer.apple.com/design/human-interface-guidelines/motion): purposeful, brief and optional feedback, without delaying actions. Native page dissolves use the progressive-enhancement approach in [WebKit's cross-document View Transitions article](https://webkit.org/blog/16967/two-lines-of-cross-document-view-transitions-code-you-can-use-on-every-website-today/). The [Vercel Web Interface Guidelines](https://github.com/vercel-labs/web-interface-guidelines/blob/main/command.md) informed the review of focus, touch targets, responsive type, native navigation and reduced motion. These references are guidance; no third-party library or copied asset is bundled by this refinement.
