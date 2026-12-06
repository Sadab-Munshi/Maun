# Quiet Signal Phase 1 contrast check

Ratios calculated with the WCAG 2.x sRGB relative-luminance formula; threshold 4.5:1 for normal text and 3:1 for large text/meaningful graphical objects. Palette values are from design (3).md. The ratios below are foreground against the listed role background; they are not a substitute for checking all rendered combinations.

| Pair | Ratio | AA normal text |
|---|---:|---|
| Light text-primary `#17211B` / canvas `#F7F6F1` | 15.28:1 | Pass |
| Light text-secondary `#5F6B63` / surface `#FFFFFF` | 5.57:1 | Pass |
| Light brand `#2E7058` / surface `#FFFFFF` | 5.87:1 | Pass |
| Light success `#216B4F` / surface `#FFFFFF` | 6.40:1 | Pass |
| Light warning `#8A5600` / surface `#FFFFFF` | 6.16:1 | Pass |
| Light danger `#B3261E` / surface `#FFFFFF` | 6.54:1 | Pass |
| Dark text-primary `#F0F5F1` / surface `#151E18` | 15.47:1 | Pass |
| Dark text-secondary `#B3C0B7` / surface `#151E18` | 9.05:1 | Pass |
| Dark text-tertiary `#8F9C93` / surface `#151E18` | 5.97:1 | Pass |
| Dark brand `#83C9A7` / surface `#151E18` | 8.84:1 | Pass |
| Dark success `#8AD2AE` / surface `#151E18` | 9.68:1 | Pass |
| Dark warning `#F3C66D` / surface `#151E18` | 10.65:1 | Pass |
| Dark danger `#FFB4AB` / surface `#151E18` | 10.05:1 | Pass |
| Adjusted light text-tertiary `#6B756D` / white surface | 4.78:1 | Pass |

**Palette refinement:** the proposed light tertiary value `#778179` gives 4.04:1 against white and fails normal-text AA. `QuietSignalPalette` therefore darkens this token to `#6B756D` (4.78:1). This is the one documented spec-value adjustment to meet the spec's own AA requirement. Disabled content and outgoing bubble metadata require checks against their actual component backgrounds. The palette's named colors are role samples; all status colors require accompanying text/icon labels.
