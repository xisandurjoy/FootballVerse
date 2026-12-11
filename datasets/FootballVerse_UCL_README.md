# FootballVerse — European Cup + UEFA Champions League (research v0.1)

Scope: 1970/71–2025/26 inclusive, 56 seasons, 448 club-season squads. European Cup through 1991/92 and UEFA Champions League from 1992/93. Each season covers the last eight teams (quarterfinals, or last-eight group stage in 1991/92–1993/94). This is an appearance-based roster, not a complete registration list. No data was copied from 7a0.

## Data sources
- UEFA competition statistics: https://compstats.uefa.com/v1/player-ranking?competitionId=1&seasonYear=1970&stats=matches_appearance,goals&offset=0&limit=500 ; paginated across seasons. Historical season key 1970–2006 corresponds to starting year, 2008 onward to ending year. This is reflected in sourceSeasonKey; verified by comparing the club sets with match results. Includes qualifying rounds where the source counts them.
- UEFA player metadata: https://comp.uefa.com/v2/players?playerIds=9661 ; batched player IDs; recent lists from https://comp.uefa.com/v2/players?competitionId=1&seasonYear=2026&offset=0&limit=500. Recent metadata's club registration fields are used only when club ID matches the appearance record, and are still not archived registration proof.
- Historical match and player metadata mirror: CharlieGnomo, https://github.com/CharlieGnomo ; repository UEFA Champions League data (Apache-2.0 repository license does not necessarily grant UEFA source data or imagery rights). UEFA historical results: https://www.uefa.com/uefachampionsleague/history/
- CSKA Sofia historical UEFA club identifier 2608297 replaces older mirror ID 50076 for the relevant seasons: https://www.uefa.com/uefachampionsleague/history/clubs/2608297--cska-sofia/
- World Cup player crosswalk uses FootballVerse_WorldCup_1970-2026.json (see its own README, including attribution and share-alike requirements for adapted Fjelstul data). Match by date of birth and name or corroborating name variants; uncertain and known twin cases remain separate. Cross-competition links are candidates; review before release.
- Photo candidates: existing World Cup Wikimedia references when available, otherwise UEFA source image references. UEFA references are not checked for image existence, portrait correctness, individual licensing, or redistribution permission. Do not hotlink or publish without permission. Wikimedia candidates likewise need individual license and attribution review. Render a silhouette if no cleared photo exists.

## Rating (original estimated game rating, not official EA, FIFA, or UEFA rating)
round(70 + 15 * appearances / maxSquadAppearances + stageBonus + min(8, goals * roleWeight)), maximum 98.
stageBonus: champion 5, runner-up 4, semifinal 3, quarterfinal/last-eight 2.
roleWeight: forwards 1.15; other positions 1.5. Goals omitted by ranking source are treated as zero. This is a contribution proxy and needs manual balancing, especially across eras and positions.

## Draft integration
MongoDB:
```
mongoimport --db footballverse --collection uclSquads --file FootballVerse_UCL_EuropeanCup_1970-2026.json --jsonArray
```
Use season + teamId to identify a squad and playerId to enforce global room pick uniqueness. The same UEFA player ID is retained across seasons; aliases sharing a WC ID should be blocked as one identity. Do not use _id for pick uniqueness.
- naturalPositions lists only role candidates where a specific role was available. Generic WINGER or FULL_BACK is NOT automatically assigned both sides. Missing precise roles must not be treated as eligible for all slots.
- draftReady conservatively marks named GK records with explicit source goalkeeper role. Other role candidates need season-level validation. As delivered, this is not production-ready for a strict natural-position draft.
- jerseyNumber is null if no matching season/club source metadata was available. Historic shirt numbers must not be inferred.
- Missing names remain null with UEFA player ID. Do not show these as selectable.
- SquadCoverage lists all 448 squad keys and counts; registeredRosterComplete is false for all. Players who never appeared are not included.
- Club labels mostly reflect the UEFA modern names, with Steaua București historical alias for 1985/86–2016/17; additional historical name normalization may be needed.
- No site or game was deployed.

## Verified coverage
```json
{
  "records": 9493,
  "namedRecords": 9450,
  "uniqueGameIDs": 5088,
  "squads": 448,
  "photoCandidates": 6124,
  "jerseyNumbers": 438,
  "exactGoalkeeperDraftReady": 591,
  "rolesIncludingCandidates": 2244,
  "WCLinkedUniqueIDs": 966
}
```
