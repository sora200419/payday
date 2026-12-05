# Design: PayDay

<!-- Fill before the first UI slice (slice 1). Keep direction, tokens, screen list and mockup links only. -->

## Direction
TODO: clean fintech feel (calm, trustworthy, numbers first). References: TODO.

## Mockups
- TODO: core screens mockup link

## Tokens
| Token | Light | Dark |
| --- | --- | --- |
| Background | TODO | TODO |
| Text | TODO | TODO |
| Accent | TODO | TODO |
| Danger | TODO | TODO |

- Font: TODO
- Spacing scale: 4 / 8 / 12 / 16 / 24 / 32
- Radius: TODO

## Screens (core path first)
| Screen | Step in core path | Loading | Empty | Error |
| --- | --- | --- | --- | --- |
| Sign in | 1 | button spinner | — | inline message |
| My earnings (creator) | 3, 6 | skeleton list | "No earnings yet" | retry banner |
| Earnings entry (admin) | 2 | disabled submit | — | inline field errors |
| Payout batches (admin) | 4, 5 | skeleton list | "No batches yet" | retry banner; UNKNOWN shown as "needs manual check" |

## Baseline
- Works at phone width (375 logical px) without horizontal scroll.
- Text contrast at least 4.5:1; tap targets at least 48dp.
- Every form: inline validation, disabled submit while sending, actionable error message.
