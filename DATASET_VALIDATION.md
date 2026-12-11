# FootballVerse dataset validation

Generated from the archive and separate position overlay using the application’s strict eligibility rules.

| Competition | Squads | Records | Unique footballers | Previously eligible records | Newly eligible records | Extra roles on eligible records | Remaining unverified outfield or unresolved records | Eligible unique footballers |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| WORLD_CUP | 120 | 2744 | 2268 | 418 | 1815 | 8 | 511 | 1808 |
| UCL | 448 | 9493 | 5088 | 588 | 4595 | 0 | 4310 | 2342 |

| Competition | Eligible canonical identities by natural position |
|---|---|
| WORLD_CUP | AM 159, CB 306, CF 31, CM 178, DM 140, GK 272, LB 120, LM 33, LW 77, RB 136, RM 52, RW 55, ST 267 |
| UCL | AM 175, CB 402, CF 41, CM 287, DM 230, GK 322, LB 179, LM 42, LW 135, RB 197, RM 40, RW 151, ST 362 |

| Competition | Seats | Room creation | Example viable formation plan |
|---|---:|---|---|
| WORLD_CUP | 2 | Available | 4-3-3, 4-3-3 |
| WORLD_CUP | 4 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3 |
| WORLD_CUP | 8 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3 |
| WORLD_CUP | 16 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3 |
| UCL | 2 | Available | 4-3-3, 4-3-3 |
| UCL | 4 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3 |
| UCL | 8 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3 |
| UCL | 16 | Available | 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3, 4-3-3 |

A formation column checks whether every participant can use that formation simultaneously. Mixed formations are checked against the actual lineup requirements at kickoff.

| Competition | Formation | 2 seats | 4 seats | 8 seats | 16 seats |
|---|---|---|---|---|---|
| WORLD_CUP | 4-3-3 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 4-4-2 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 4-2-3-1 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 3-5-2 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 3-4-3 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 4-1-4-1 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 4-3-1-2 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 5-3-2 | Yes | Yes | Yes | Yes |
| WORLD_CUP | 5-4-1 | Yes | Yes | Yes | Yes |
| UCL | 4-3-3 | Yes | Yes | Yes | Yes |
| UCL | 4-4-2 | Yes | Yes | Yes | Yes |
| UCL | 4-2-3-1 | Yes | Yes | Yes | Yes |
| UCL | 3-5-2 | Yes | Yes | Yes | Yes |
| UCL | 3-4-3 | Yes | Yes | Yes | Yes |
| UCL | 4-1-4-1 | Yes | Yes | Yes | Yes |
| UCL | 4-3-1-2 | Yes | Yes | Yes | Yes |
| UCL | 5-3-2 | Yes | Yes | Yes | Yes |
| UCL | 5-4-1 | Yes | Yes | Yes | Yes |

| Competition | Era | Squads with eligible players / total squads | Eligible records / total records | Enriched records |
|---|---|---|---|---:|
| WORLD_CUP | 1970s | 24 / 24 | 349 / 528 | 277 |
| WORLD_CUP | 1980s | 16 / 16 | 258 / 352 | 210 |
| WORLD_CUP | 1990s | 24 / 24 | 466 / 528 | 396 |
| WORLD_CUP | 2000s | 16 / 16 | 337 / 368 | 289 |
| WORLD_CUP | 2010s | 24 / 24 | 534 / 552 | 462 |
| WORLD_CUP | 2020s | 15 / 16 | 289 / 416 | 189 |
| UCL | 1970s | 62 / 80 | 180 / 1389 | 107 |
| UCL | 1980s | 74 / 80 | 204 / 1447 | 130 |
| UCL | 1990s | 79 / 80 | 610 / 1691 | 516 |
| UCL | 2000s | 80 / 80 | 1488 / 1910 | 1357 |
| UCL | 2010s | 80 / 80 | 1685 / 1879 | 1556 |
| UCL | 2020s | 48 / 48 | 1016 / 1177 | 929 |

- UCL registration coverage is incomplete for 448 squads. The archive records competition appearances.
- WC26 identifiers pending cross-season identity review and incomplete or candidate roles are excluded from strict picks. Exact 2026 secondary-source positions require the source’s draft-ready flag and a resolved player ID.
- Both sources already use integer FootballVerse ratings on a 1–99 scale. Ratings are preserved unchanged.
- Profile references are preserved for review. The UI uses local silhouettes because individual rights are uncleared.
