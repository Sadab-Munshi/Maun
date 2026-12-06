# Quiet Signal implementation assumptions

## Phase 1

- Stack is the repository's existing Kotlin + Jetpack Compose Android app; the user confirmed this assumption.
- The supplied `design (3).md` is available from the uploaded attachment. `uploads/02_chat_main.png` is not present in the checkout or upload directory, so the implementation uses only the written token/specification values; the chat anchor has not been visually sampled.
- The supplied markdown specifies the component family and measurements, but does not define exact icon artwork, elevation values beyond overlay-only elevation, empty-state illustrations, or content for every individual screen state. Those remain implementation choices; no new product behavior should be inferred.
- The attached brief calls §7 a 67-screen set, but §7 itself presents a nine-group treatment map rather than a numbered list of all 67 screen names/states. Use the existing app screen/state model to map the 67 views; do not fabricate capabilities to fill a count.
- WCAG checks in this phase cover specified text/status color pairs, not rendered edge cases, images, focus indicators, disabled-state interaction, or every combination of component surfaces. Device-level verification remains necessary.

## Deferred to later phases

- The repository's existing screenshot test class defines 68 named screen/state fixtures. The screenshot workflow now captures each fixture in both themes and at both 100% and 200% font scale (272 images). The source design's §7 does not provide 67 individually named screens, so the 68 existing fixtures cannot be truthfully claimed as a one-to-one inventory of a specified 67-screen list; the fixtures map to the nine documented groups and existing app states.
- Confirmation wording for irreversible actions must preserve existing security copy. If current product copy conflicts with the proposed wording, existing security claims are not to be altered without product/security-owner confirmation.
