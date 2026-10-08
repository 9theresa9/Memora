# Light-blue photo-book homepage

This is the user-selected light, pale-blue direction, implemented on the homepage for screenshot review. The preceding grey/white, dashboard-like prototype was not accepted. The rest of the site has not yet been structurally redesigned.

## A personal photo-book spread

The first spread pairs a real chapter title, set at 56–72px on desktop, with a large white-framed sky/sea cover. The site background is visibly pale blue (`#eaf5ff`), with blue ink (`#153a5c`) and quiet supporting text. Existing system fonts are used; no font request or animation library is added.

The cover chapter is the last ongoing chapter in the existing chronological order, falling back to the last chapter when none is ongoing. An empty archive introduces the first-chapter action without inventing a title or biography. Native buttons open the selected chapter or begin an experience already associated with it.

Below the cover, the latest saved reflection appears as a full-width reading excerpt, not a dark dashboard card or right-hand sidebar. The chapter list follows an asymmetrical two-column sequence on wider screens and a readable stacked sequence on narrow screens. Recent experiences follow on a light reading surface. No fake experiences, counts, dates or reflections are seeded by the application.

All homepage styles remain scoped to `.home-prototype`. Existing routes, form behavior, owner isolation, CSRF and JavaScript are preserved. The top navigation remains in document flow. No scrolling is intercepted. Buttons retain 44px-or-larger targets and visible focus. Press/page-transition motion remains optional, and reduced-motion/transparency settings are respected. The cover's dimensions reserve its space before loading.

## Decorative image provenance

`src/main/resources/static/sky-cover.jpg` is a 1672×941 AI-generated decorative sky/sea cover, created for this interface with the built-in image generation tool. It is not a photograph taken by the user, a location record, or evidence of a personal memory. Its visible caption identifies it as “AI 生成装饰封面”. It contains no people, text, logos or personal data. The JPEG was visually inspected before integration.

The original generated image was optimized to a local JPEG by the asset worker. Image SHA-256: `e6394b102de3ca9832288ae24e4124ac8d059db5222b67faa4e01227c762c399`. The decorative asset uses the same content-hash resource chain as styles/scripts and is publicly readable; personal uploaded photographs remain protected under `/media/`.

## Data and cache behavior

The saved reflection query remains scoped to the authenticated owner, joins the target with that same owner, excludes trashed experiences, orders by creation time, and limits the excerpt to 360 characters. Stage-level reflections remain eligible. All saved text is escaped by Thymeleaf.

Spring's content-version resource chain rewrites shared stylesheet/script references on every page and the homepage cover reference to content-hashed URLs. Incorrect hashes return 404. This avoids mixing new templates with cached old assets. Private pages remain no-store.

Each preview is copied to a unique immutable JAR filename before launch. Run this copy, never Maven's writable `target` artifact, while continuing development. Stop the previous server before opening the same H2 data directory with a new build.

## Verification

54 Java tests and 10 dependency-free JavaScript behavior tests passed after this change. Three new homepage tests first failed, then passed, covering the selected ongoing/last chapter, native associated actions, an honest empty archive, and the public hashed decorative image with explicit dimensions. A new caption-contrast regression first reproduced insufficient contrast, then passed after the small-text colors were strengthened. An actual-browser review then caught forced balanced wrapping splitting a CJK phrase; a regression now requires natural strict CJK wrapping for the large title, while preserving the saved text.

Corrected desktop and full-page screenshots from the actual immutable JAR were inspected by the implementation worker and parent. The title wraps naturally without changing the stored fixture text, and the image, actions and reflection excerpt are readable without overlap. This verifies desktop rendering; user aesthetic approval remains a separate step. True mobile emulation, reduced-motion runtime switching and JavaScript-disabled browser checks remain unverified in the available managed browser.
