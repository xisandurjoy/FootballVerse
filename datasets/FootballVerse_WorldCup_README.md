# FootballVerse — World Cup draft data (research v0.1)

Scope: top eight teams from each men's World Cup, 1970–2026 inclusive. All 120 squads, 2,744 roster entries. Historical records 1970–2022 come from the Fjelstul World Cup Database; 2026 names/number/position group/DOB/caps/goals come from FIFA's official final squad PDF. No 7a0 content was used.

## Coverage
```json
{
  "entries": 2744,
  "squads": 120,
  "uniquePlayers": 2268,
  "photos": 704,
  "uniquePhotos": 559,
  "exactPositions": 535,
  "positionStatus": {
    "source_exact": 358,
    "career_claim_not_year_verified": 9,
    "verified_group_only": 2209,
    "secondary_source_exact": 168
  },
  "draftReady": 526
}
```

## Sources and licensing
- Joshua C. Fjelstul, Fjelstul World Cup Database, https://github.com/jfjelstul/worldcup/tree/master/data-csv (CC BY-SA 4.0; preserve attribution and share-alike for adapted dataset portions; verify terms before any commercial release). Tables: squads, players, matches, tournament_standings, player_appearances, goals, award_winners.
- FIFA 2026 official squad list, https://fdp.fifa.org/assetspublic/ce281/pdf/SquadLists-English.pdf (version 1, 19 July 2026). FIFA final standings https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/final-tournament-standings.
- 2026 detailed role candidates: https://github.com/DgrnBoi/Ultimate-World-Cup-Dataset (CC BY 4.0 as declared in its README). Only carried through when name and shirt number agree and the role group agrees with FIFA. Review before production.
- Wikimedia/Wikidata, player-specific Wikipedia and Commons links in rows. Photos are free-filtered thumbnail candidates, not individually license-verified. Confirm author, license, attribution, and image identity before publishing. Photos are NOT guaranteed to be from the given World Cup year.
- Historical top eight: top four from tournament_standings, then quarterfinal losers (1974/1978 second-stage teams; 1982 second-stage teams ranked by points, goal difference, goals). finishOrder is a local ordering not an official tie-broken rank. 2026 Morocco and Switzerland tied seventh in FIFA standings.

## Rating formula (not official or EA FC ratings)
1970–2022: round(70 + 9*starts/teamMatches + 4*appearances/teamMatches + 0.65*(9-finishOrder) + min(6, goals*roleWeight) + min(7, 4*awardCount)), cap 98. roleWeight = 1.3 forwards, 1.7 others. Starter frequency is a proxy for contribution, not a direct performance grade; manual tuning recommended.
2026: provisional career proxy using FIFA caps and goals (not tournament-specific performance): round(73 + min(14,4*ln(1+caps/5)) + min(5,internationalGoals*0.12) + (9-finishOrder)*0.55), cap 98. Replace with tournament performance model when reliable event data is available.
These ratings are original game estimates, not historical fact.

## Integration
MongoDB import: mongoimport --db footballverse --collection worldCupSquads --file FootballVerse_WorldCup_1970-2026.json --jsonArray
Use playerId (not _id) for global in-room pick uniqueness. Historical source IDs persist across tournaments. 2026 IDs were linked using DOB + surname where unambiguous; new WC26 IDs need cross-season identity review before production.
Use naturalPositions for slot matching. Empty means missing detailed role, NOT permission to place in any position. Historical sources often provide four broad groups only; no arbitrary LB/RB/ST assignments were invented. career_claim_not_year_verified is a career-level candidate only. Do not launch strict draft mode with unresolved position entries; finish detailed position curation first. If profilePicture is null, render a default silhouette. Candidate photos require individual rights clearance and attribution. Wikimedia rate limits prevented full image and position enrichment.
