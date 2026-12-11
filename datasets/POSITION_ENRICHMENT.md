# Historical position enrichment

`FootballVerse_PositionEnrichment.json` is a separate, versioned overlay for the two supplied player archives. Each entry identifies the season record, original player ID, date of birth, specific supported positions, and source evidence. The importer validates the identity fields against the archive, retains existing verified season roles, and persists the added evidence as `positionEnrichment` in `footballverse.player_seasons`. Ratings, images, original IDs, squad membership, and source rows remain available through the existing fields and provenance.

## Evidence and identity checks

- Dated national team rosters verify nationality, age, and roster context against the original tournament membership. Player names and dates of birth must agree exactly after normalizing case, accents, and punctuation. National-year roles describe the archive's named role for that player. [National Football Teams](https://www.national-football-teams.com/national.html)
- Transfermarkt profiles require a unique exact name or corroborated name variant and birth-date match across the source profile tables. Where available, competition lineups also require the matching club or national team and edition. An exact lineup role must occur in at least two starts and account for at least a quarter of that player's listed starts in the competition and edition. A profile-only fallback uses a specific career role with no conflicting second profile role. [Transfermarkt dataset publication](https://github.com/dcaribou/transfermarkt-datasets), [historical profile archive](https://github.com/salimt/football-datasets)
- The supplied verified World Cup/UEFA identity links can carry evidence across competitions when birth dates agree and the source season is nearby. Crosswalk evidence is marked separately. The overlay does not create new canonical merges. Provisional WC26 identities and ambiguous matches stay unresolved.
- Source groups constrain new roles when provided. Broad player groups are never expanded into specific positions. Terminology aliases such as Centre-Back, Central Midfield, and Centre-Forward map to CB, CM, and ST. Secondary striker maps to CF. The original evidence label and the overlay's canonical position remain distinct.
- The England 1990 check confirms Gary Stevens at RB, Stuart Pearce at LB, Neil Webb at CM, Des Walker and Terry Butcher at CB, and Peter Shilton at GK. Webb also carries RM from the dated national archive. [England 1990 national roster](https://www.national-football-teams.com/country/59/1990/England.html), [England detailed Transfermarkt squad](https://www.transfermarkt.co.uk/england/kader/verein/3299/saison_id/1990)

## Rebuild the mapping

The generator reads local snapshots. Place the published `players.csv.gz`, `games.csv.gz`, and `game_lineups.csv.gz` from the Transfermarkt dataset release in a source directory. Add the historical profile table as `historical-profiles.csv` and the dated national squad pages as `nft-<lowercase archive team code>-<year>.html`. Check the source links above for the release and country roster pages.

```powershell
py datasets/tools/build_position_enrichment.py --sources target/position-sources
```

Review differences in the generated overlay and the updated feasibility matrix before publishing a refreshed catalog. The generator reads the supplied historical JSON files and writes the position overlay. Spring imports the overlay from disk at startup, so resuming a running process requires a restart to load it. Raw downloads and third-party media are outside the committed overlay.
