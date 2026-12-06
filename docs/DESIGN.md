# Design: PayDay

<!-- Fill before the first UI slice (slice 1). Keep direction, tokens, screen list and mockup links only. -->

## Direction
Clean fintech feel: calm, trustworthy, numbers first. Material 3 with one teal accent; no decoration beyond what the numbers need.

## Mockups
- None yet; the built sign-in and home screens are the reference (`mobile/lib/screens/`).

## Tokens
Material 3 `ColorScheme.fromSeed` from the accent, light and dark (`mobile/lib/app.dart`).

| Token | Light | Dark |
| --- | --- | --- |
| Background | M3 surface from seed | M3 surface from seed |
| Text | M3 onSurface | M3 onSurface |
| Accent (seed) | `#0F766E` | `#0F766E` |
| Danger | M3 error | M3 error |

- Font: platform default (Roboto on Android)
- Spacing scale: 4 / 8 / 12 / 16 / 24 / 32
- Radius: M3 defaults; text fields outlined

## Screens (core path first)
| Screen | Step in core path | Loading | Empty | Error |
| --- | --- | --- | --- | --- |
| Sign in | 1 | button spinner, fields and button disabled | — | inline field validation; inline message ("Email or password is incorrect." never says which) |
| Home (who am I) | 1 | centered spinner | — | message + Retry; a rejected token signs out to Sign in |
| My earnings (creator) | 3, 6 | skeleton list | "No earnings yet" | retry banner |
| Earnings entry (admin) | 2 | disabled submit | — | inline field errors |
| Payout batches (admin) | 4, 5 | skeleton list | "No batches yet" | retry banner; UNKNOWN shown as "needs manual check" |

## Baseline
- Works at phone width (375 logical px) without horizontal scroll.
- Text contrast at least 4.5:1; tap targets at least 48dp.
- Every form: inline validation, disabled submit while sending, actionable error message.
