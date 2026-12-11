"""Build the reviewed position overlay from local source snapshots. Uses Python's standard library."""

import argparse
import csv
import gzip
import html
import json
import re
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path
from urllib.parse import unquote

WORLD_CUP = "FootballVerse_WorldCup_1970-2026.json"
CLUB = "FootballVerse_UCL_EuropeanCup_1970-2026.json"
OUTPUT = "FootballVerse_PositionEnrichment.json"
EXACT = {"source_exact", "source_exact_goalkeeper", "secondary_source_exact"}
NFT = "https://www.national-football-teams.com"
POSITIONS = {
    "goalkeeper": "GK", "centre back": "CB", "center back": "CB",
    "left back": "LB", "right back": "RB", "left wing back": "LWB", "right wing back": "RWB",
    "defensive midfielder": "DM", "defensive midfield": "DM",
    "centre midfielder": "CM", "central midfielder": "CM", "central midfield": "CM",
    "attacking midfielder": "AM", "attacking midfield": "AM",
    "left midfielder": "LM", "left midfield": "LM", "right midfielder": "RM", "right midfield": "RM",
    "left winger": "LW", "right winger": "RW", "centre forward": "ST", "center forward": "ST",
    "striker": "ST", "secondary striker": "CF", "second striker": "CF",
}
GROUPS = {
    "GK": {"GK"}, "DF": {"CB", "LB", "RB", "LWB", "RWB"},
    "MF": {"DM", "CM", "AM", "LM", "RM", "LW", "RW"},
    "FW": {"LW", "RW", "CF", "ST"},
}
MANUAL = {
    "wc-1990-ENG-4": ("P-17303", "1963-07-30", {"CM"},
        "https://www.transfermarkt.co.uk/england/kader/verein/3299/saison_id/1990"),
}


def normal(value):
    value = (value or "").casefold().translate(str.maketrans("łøđðıæœ", "loddiao"))
    return " ".join(re.findall(r"[a-z0-9]+", unicodedata.normalize("NFKD", value)
                               .encode("ascii", "ignore").decode()))


def role(value):
    return POSITIONS.get(normal(value))


def name_keys(*names):
    return {normal(re.sub(r"\s*\([^)]*\)$", "", name)) for name in names if name} - {""}


def archive_names(row):
    wiki = unquote((row.get("wikiUrl") or "").split("/")[-1]).replace("_", " ")
    return name_keys(row.get("name"), row.get("shirtName"), wiki)


def date(value):
    return (value or "")[:10]


def csv_rows(root, filename):
    path = root / filename
    opener = gzip.open if filename.endswith(".gz") else open
    if not path.is_file():
        return
    with opener(path, "rt", encoding="utf-8-sig", newline="") as file:
        yield from csv.DictReader(file)


def evidence(scope, positions, url, **details):
    return {"scope": scope, "positions": sorted(positions), "url": url, **details}


def profiles(root):
    by_name = defaultdict(set)
    by_id = defaultdict(list)
    for modern, filename in ((True, "players.csv.gz"), (False, "historical-profiles.csv")):
        for row in csv_rows(root, filename):
            player_id = row["player_id"]
            birth = date(row.get("date_of_birth"))
            names = name_keys(row.get("name"), row.get("player_name"), row.get("name_in_home_country"),
                              (row.get("player_slug") or "").replace("-", " "))
            if not birth or not player_id or not names:
                continue
            for name in names:
                by_name[birth, name].add(player_id)
            raw = row.get("sub_position") if modern else row.get("position", "").split(" - ")[-1]
            explicit = role(raw) or (role(row.get("position")) if modern else None)
            by_id[player_id].append((birth, explicit))
    return by_name, by_id


def profile_id(row, profile_index, profile_rows):
    birth = row.get("birthDate")
    matches = {pid for name in archive_names(row) for pid in profile_index.get((birth, name), ())}
    if len(matches) != 1:
        return None
    player_id = matches.pop()
    if {birthday for birthday, _ in profile_rows[player_id]} == {birth}:
        return player_id
    return None


def tournament_names(value):
    ignored = {"fc", "cf", "ac", "afc", "as", "sc", "fk", "sk", "cd", "ssc", "sv", "rsc", "sl"}
    key = " ".join(token for token in normal(value).split() if token not in ignored)
    return {
        "psg": "paris saint germain", "internazionale milano": "inter milan",
        "inter": "inter milan", "manchester utd": "manchester united",
        "bayern munich": "bayern munchen", "sporting cp": "sporting lisbon",
        "atletico de madrid": "atletico madrid", "borussia monchengladbach": "borussia m gladbach",
        "crvena zvezda": "red star belgrade", "west germany": "germany",
        "korea republic": "south korea", "usa": "united states", "turkiye": "turkey",
        "ireland": "republic of ireland",
    }.get(key, key)


def tournament_lineups(root, identities):
    games = {}
    for game in csv_rows(root, "games.csv.gz"):
        kind = game["competition_id"]
        if kind not in {"CL", "FIWC"}:
            continue
        year = int(game["season"]) + 1 if kind == "CL" else int(game["date"][:4])
        teams = {game[f"{side}_club_id"]: tournament_names(game[f"{side}_club_name"])
                 for side in ("home", "away")}
        games[game["game_id"]] = (kind, year, teams)
    starts = defaultdict(lambda: defaultdict(set))
    for lineup in csv_rows(root, "game_lineups.csv.gz"):
        player_id = lineup["player_id"]
        if lineup["type"] != "starting_lineup" or player_id not in identities:
            continue
        game_id = lineup["game_id"]
        position = role(lineup["position"])
        if game_id not in games or not position:
            continue
        kind, year, teams = games[game_id]
        team = teams.get(lineup["club_id"])
        if team:
            starts[kind, year, team, player_id][position].add(game_id)
    return starts


def roster_positions(path):
    page = path.read_text(encoding="utf-8")
    canonical = re.search(r'<link rel="canonical" href="([^"]+)"', page)
    if not canonical or not canonical[1].startswith(NFT + "/country/"):
        return [], ""
    rows = []
    for entry in re.findall(r"<tr\b[^>]*>(.*?)</tr>", page, re.DOTALL):
        player = re.search(r'<a href="(/player/[^"]+)"[^>]*>(.*?)</a>', entry, re.DOTALL)
        cells = re.findall(r"<td\b[^>]*>(.*?)</td>", entry, re.DOTALL)
        if not player or len(cells) < 2:
            continue
        born = re.search(r'<time datetime="(\d{4}-\d{2}-\d{2})"', cells[0])
        guess = role(html.unescape(re.sub(r"<[^>]+>", "", cells[1])))
        if born:
            rows.append((born[1], normal(html.unescape(re.sub(r"<[^>]+>", "", player[2]))),
                         guess, NFT + player[1]))
    return rows, canonical[1]


def national_evidence(world, root):
    rosters = {}
    resolved = {}
    for row in world:
        key = row["teamCode"].lower(), row["year"]
        if key not in rosters:
            path = root / f"nft-{key[0]}-{key[1]}.html"
            rosters[key] = roster_positions(path) if path.is_file() else ([], "")
        roster, url = rosters[key]
        if f"/{row['year']}/" not in url:
            continue
        matches = [(position, profile) for birth, name, position, profile in roster
                   if birth == row.get("birthDate") and name in archive_names(row)]
        if len(matches) == 1 and matches[0][0]:
            position, profile = matches[0]
            resolved[row["_id"]] = evidence("national_year_roster", {position}, url, playerUrl=profile)
    return resolved


def archive_evidence(row, profile, profile_rows, starts, national):
    entries = []
    key = row["_id"]
    if key in MANUAL:
        player_id, born, positions, url = MANUAL[key]
        if (row["playerId"], row["birthDate"]) != (player_id, born):
            raise ValueError(f"Manual evidence no longer matches {key}")
        entries.append(evidence("dated_roster_review", positions, url))
    if national:
        entries.append(national)
    if profile:
        is_club = row["competition"] == "UCL"
        team = tournament_names(row["club"] if is_club else row["nation"])
        recurring = starts.get(("CL" if is_club else "FIWC", row["year"], team, profile), {})
        count = sum(map(len, recurring.values()))
        supported = {p for p, games in recurring.items() if len(games) >= 2 and len(games) * 4 >= count}
        if supported:
            game_ids = sorted({game for p in supported for game in recurring[p]})
            entries.append(evidence("competition_starting_lineups", supported,
                f"https://www.transfermarkt.co.uk/spielbericht/index/spielbericht/{game_ids[0]}",
                playerId=profile, gameIds=game_ids))
        career = {p for _, p in profile_rows[profile] if p}
        if len(career) == 1:
            entries.append(evidence("career_profile", career,
                f"https://www.transfermarkt.co.uk/footballer/profil/spieler/{profile}", playerId=profile))
    return entries


def compatible(row, positions):
    allowed = GROUPS.get(row.get("positionGroup"))
    return set(positions) if allowed is None else set(positions) & allowed


def select_evidence(row, entries):
    seasonal = [e for e in entries if e["scope"] != "career_profile"]
    retained = [e for e in (seasonal or entries) if compatible(row, e["positions"])]
    positions = {p for e in retained for p in compatible(row, e["positions"])}
    if "GK" in positions and len(positions) > 1:
        return set(), []
    return positions, retained


def compact_write(path, mapping):
    with path.open("w", encoding="utf8", newline="\n") as output:
        output.write('{"version":1,"records":[\n')
        for index, row in enumerate(mapping):
            output.write(("," if index else "") + json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
        output.write("]}\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--datasets", type=Path, default=Path("datasets"))
    parser.add_argument("--sources", type=Path, required=True)
    args = parser.parse_args()
    world, club = (json.loads((args.datasets / filename).read_text(encoding="utf8")) for filename in (WORLD_CUP, CLUB))
    rows = world + club
    index, profile_rows = profiles(args.sources)
    profile_links = {r["_id"]: pid for r in rows if (pid := profile_id(r, index, profile_rows))}
    starts = tournament_lineups(args.sources, set(profile_links.values()))
    national = national_evidence(world, args.sources)
    evidence_by_record = {r["_id"]: archive_evidence(r, profile_links.get(r["_id"]), profile_rows, starts, national.get(r["_id"]))
                          for r in rows}
    club_positions = defaultdict(list)
    for row in club:
        if row.get("identityStatus") != "wc_dob_name_match" or not row.get("birthDate"):
            continue
        for item in evidence_by_record[row["_id"]]:
            if item["scope"] == "competition_starting_lineups":
                club_positions[row["playerId"], row["birthDate"]].append((row["year"], item, row["_id"]))
    world_positions = defaultdict(list)
    for row in world:
        positions = set(row["naturalPositions"]) if row["positionStatus"] in EXACT and row["draftReady"] else set()
        national_entry = national.get(row["_id"])
        if national_entry:
            positions.update(compatible(row, national_entry["positions"]))
        if positions and not row["playerId"].startswith("WC26-") and row.get("birthDate"):
            world_positions[row["playerId"], row["birthDate"]].append((row["year"], positions, row, national_entry))
    mapping = []
    counts = Counter()
    for row in rows:
        if not row.get("name") or not row.get("birthDate") or row["playerId"].startswith("WC26-"):
            continue
        entries = evidence_by_record[row["_id"]]
        positions, used = select_evidence(row, entries)
        if not positions and row["competition"] == "UCL" and row.get("identityStatus") == "wc_dob_name_match":
            linked = world_positions.get((row["playerId"], row["birthDate"]), ())
            for year, roles, wc_row, dated in sorted(linked, key=lambda source: abs(source[0] - row["year"])):
                if abs(year - row["year"]) > 3:
                    break
                positions = compatible(row, roles)
                if positions:
                    used = [evidence("verified_world_cup_crosswalk", positions,
                        dated["url"] if dated else wc_row.get("sourceUrl") or
                        "https://github.com/jfjelstul/worldcup/tree/master/data-csv",
                        recordId=wc_row["_id"], year=year)]
                    break
        if not positions and row["competition"] == "WORLD_CUP":
            linked = club_positions.get((row["playerId"], row["birthDate"]), ())
            for year, item, record_id in sorted(linked, key=lambda source: abs(source[0] - row["year"])):
                if abs(year - row["year"]) > 2:
                    break
                positions = compatible(row, item["positions"])
                if positions:
                    used = [evidence("verified_club_crosswalk", positions, item["url"], recordId=record_id, year=year)]
                    break
        if not positions:
            continue
        original = set(row["naturalPositions"]) if row["positionStatus"] in EXACT and row["draftReady"] else set()
        if positions <= original:
            continue
        if original and not (original & positions):
            continue
        mapping.append({"recordId": row["_id"], "playerId": row["playerId"], "birthDate": row["birthDate"],
                        "positions": sorted(positions), "evidence": used})
        counts[row["competition"]] += 1
    compact_write(args.datasets / OUTPUT, sorted(mapping, key=lambda r: r["recordId"]))
    print("Matched Transfermarkt identities:", len(profile_links), "matched national-year rosters:", len(national))
    print("Enriched season records:", dict(counts))


if __name__ == "__main__":
    main()
