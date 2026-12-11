# FootballVerse

FootballVerse is a guest-only historical football draft and knockout simulator. Create a private room, invite friends, configure your lineups, and draft one footballer per turn against a shared pool. The server runs the bracket as soon as every starting eleven is complete.

The supplied archive and position overlay support **2, 4, 8, and 16 seats in both World Cup and Club Football**. The host must choose compatible formations to start the draft. See [Dataset validation](DATASET_VALIDATION.md) for availability by position, competition, and room size.

## Local development

Use Java 21 and Node.js 22.12 or later. The Maven wrapper supplies Maven. Commands below use PowerShell from the project root. In a POSIX shell use `./mvnw`, `npm`, and `export NAME=value`.

### Run with MongoDB Atlas

Set `MONGODB_URI` in your shell or IntelliJ run configuration. Use a database user with read/write access to `footballverse`, add your development IP to the Atlas network access list, and URL-encode any special characters in the password. Set the URI database path to `/footballverse`.

```powershell
$env:MONGODB_URI = 'mongodb+srv://YOUR_USER:YOUR_URL_ENCODED_PASSWORD@YOUR_CLUSTER.mongodb.net/footballverse?retryWrites=true&w=majority'
.\mvnw.cmd spring-boot:run
```

The backend validates the input files and imports them during startup. Start Vite in a second terminal.

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run dev
```

Open `http://localhost:5173`. Vite proxies `/api` and `/ws` to Spring on port 8080. A local MongoDB instance at `mongodb://localhost:27017` also works with the default settings.

### Run without database credentials

Use this profile for a quick local game with the real archive. Rooms and results last until the backend process exits.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'memory'
.\mvnw.cmd spring-boot:run
```

To return to MongoDB mode in the same shell, run `Remove-Item Env:SPRING_PROFILES_ACTIVE`. To test separate seats on one machine, use separate browser profiles, an incognito window, or separate browsers. Tabs in the same profile share the guest session.

### Create a room and play

1. Open **Play with friends**, select a competition, bracket size, and dice duration, then create the room.
2. Copy the invite link. Everyone saves a display name, formation, and playing style, then marks themselves ready.
3. The host starts the draft. Roll in join order. Eligible players become selectable as soon as a squad is drawn. Three normal skips are available during the countdown, and a skip clears the current selection.
4. Click a footballer and then a highlighted natural-position slot to confirm immediately and advance the turn. Player selection stays open after normal skips close. Emergency dice are available when the current squad has no selectable footballer. The bracket appears automatically after the last pick.

## Production build

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run build
.\mvnw.cmd clean package
$env:MONGODB_URI = 'mongodb+srv://YOUR_USER:YOUR_URL_ENCODED_PASSWORD@YOUR_CLUSTER.mongodb.net/footballverse?retryWrites=true&w=majority'
java -jar target/footballverse-0.0.1-SNAPSHOT.jar
```

The JAR serves the frontend, REST API, and WebSocket endpoint from the same origin on port 8080. Run it with the original `datasets` directory available, or set `FOOTBALLVERSE_DATASETS` to an absolute path. Use one Spring instance for V1 live presence and the built-in STOMP broker. When deploying behind HTTPS, forward WebSocket upgrades for `/ws` and preserve the original host and origin. Invite links use the browser’s origin.

### Deploy on Render Free

1. In Render, choose **New → Blueprint** and connect the GitHub repository. The included `render.yaml` configures a Free Docker web service. You can also create a Web Service manually, select **Docker** and **Free**, and set the health check path to `/healthz`.
2. Set `MONGODB_URI` as a secret in Render. Use the Atlas SRV connection string for a database user with access to `footballverse`. Add the service's [outbound IP ranges](https://render.com/docs/outbound-ip-addresses) to the Atlas IP access list.
3. Deploy and open the assigned HTTPS URL after the health check passes. The first database import can take time. Browsers connect to `/ws` over WSS on that same host.

The image includes the historical datasets, optimized V4 WebP portraits, and photo credits. Free instances do not need a persistent disk or an image-download job to serve these files. Commit and redeploy updated cache files to publish future portrait additions. MongoDB holds rooms and results through service restarts. [Render Free limits](https://render.com/docs/free)

To test the container locally:

```sh
docker build -t footballverse .
docker run --rm -p 8080:8080 -e SPRING_PROFILES_ACTIVE=memory footballverse
```

| Variable | Purpose |
|---|---|
| `MONGODB_URI` | Required in the Render profile. Local MongoDB mode defaults to a local server. |
| `FOOTBALLVERSE_DATASETS` | Optional archive directory. Defaults to `datasets`. |
| `FOOTBALLVERSE_REPORT_PATH` | Optional output path for a fresh Markdown validation report. Use a path with an existing parent directory. |
| `PORT` | Render sets this port automatically. Defaults to 8080 locally. |
| `SPRING_PROFILES_ACTIVE` | The Docker image sets `render`. Set `memory` for credential-free local play. |
| `FOOTBALLVERSE_TEST_MONGO_URI` | Optional test-only URI for an isolated MongoDB instance. The test creates and drops its own randomly named database. |
| `FOOTBALLVERSE_URL` | Optional smoke-test target. Defaults to `http://127.0.0.1:8080`. |

[.env.example](.env.example) lists placeholders. Set values in the environment or IntelliJ. The application reads environment variables directly.

## Verification

```powershell
.\mvnw.cmd test
npm.cmd --prefix frontend run build
# With a running Spring server and Node.js 22 or later
npm.cmd --prefix frontend run test:smoke
# Optional real MongoDB integration test
$env:FOOTBALLVERSE_TEST_MONGO_URI = 'mongodb://127.0.0.1:27017/?serverSelectionTimeoutMS=5000'
.\mvnw.cmd '-Dtest=MongoPersistenceTests' test
```

The JUnit suite covers room limits, permissions, readiness, turn order, the skip budget, immediate picks, concurrent picks and skips, default and emergency dice, position validation, canonical uniqueness, complete drafts and pairings at all four sizes, reconnection, scoring, penalties, and deterministic import. The HTTP/STOMP smoke test completes real-data drafts at all four sizes in both competitions.

## Historical data and draft rules

- Original JSON stays in `datasets/`. Each normalized season record stores its original source row, including IDs, ratings, labels, source references, and image candidates. See the [World Cup source notes](datasets/FootballVerse_WorldCup_README.md) and [European Cup/UCL source notes](datasets/FootballVerse_UCL_README.md) for coverage, attribution, and terms.
- Source IDs remain available alongside canonical IDs. The importer uses the supplied World Cup/UEFA links and unambiguous World Cup Wikidata aliases. Named records qualify through the source's precise draft-ready roles or a separate, identity-checked [position overlay](datasets/POSITION_ENRICHMENT.md). Provisional `WC26-` IDs are held out pending cross-season identity review. `CDM` and `CAM` normalize to `DM` and `AM`. General role groups and unclear candidates stay in the archive.
- Both inputs already use integer FootballVerse game ratings on the same 1–99 scale. The importer preserves them. The draft shares [rights-cleared portraits](frontend/public/portraits/archive-credits.txt) by canonical player ID and falls back to a silhouette when a photo is unavailable or fails to load. Refresh the archive license metadata and credits with `node datasets/tools/refresh_portraits.mjs`.

### V4 portrait enrichment

Run this worker separately from the web app. It prioritizes high-rated players from the supplied V4 manifest, checks the face crops, and writes square WebP files and attribution incrementally. `--discover` also checks the reuse terms of identity-linked unresolved Commons references.

```sh
python -m pip install -r datasets/tools/portrait-requirements.txt
python datasets/tools/enrich_portraits_v4.py --discover
```

The app serves new portraits as they arrive and syncs approved records to MongoDB. The default cache is `datasets/portraits-v4`. For a deployment on persistent storage, set `FOOTBALLVERSE_PORTRAIT_CACHE` and pass the same directory to the worker with `--cache`.
- Initial dice sample historical squads uniformly and independently. Normal skips keep the specified team or edition, exclude the current squad, and share one three-skip budget and deadline. An unrolled turn gets one default roll after expiry. The turn stays with the active participant until a pick is confirmed.
- Room creation checks distinct goalkeepers and outfield players at competition level. The lobby checks the actual formation combination at kickoff. During the draft the server reserves enough unique footballers to fill every remaining position. A pick that would exhaust coverage for another position is labeled **Needed elsewhere**. Emergency dice sample a different squad with at least one viable pick. If a changed catalog makes a saved draft impossible, the host can explicitly reset that draft and return everyone to the lobby.

## Ratings and simulation

Overall is the rounded mean of the selected players’ season ratings. Attack and defense are separately rounded weighted means of the occupied positions. A missing applicable rating is shown as a dash.

| Position | Attack weight | Defense weight |
|---|---:|---:|
| GK | 0 | 1.20 |
| CB | 0.08 | 1.00 |
| LB, RB, LWB, RWB | 0.27 | 1.00 |
| DM | 0.42 | 0.82 |
| CM, LM, RM | 0.68 | 0.55 |
| AM | 0.82 | 0.30 |
| LW, RW, CF, ST | 1.00 | 0.17 |

Each side’s scoring rate begins at 1.37 goals. Attack versus opposing defense and the overall rating difference adjust the rate exponentially. The engine also accounts for forwards, opposing defenders, both playing styles, and a bounded random adjustment. Rates are clamped to 0.22–4.2 and sampled independently as Poisson scores. Each goal goes to a drafted player, with probabilities weighted by rating and position. Draws go to a five-kick shootout with early clinching and sudden death. Bracket seeds come from join order.

## Storage and synchronization

MongoDB stores normalized history in `canonical_players`, `historical_squads`, and `player_seasons`. The importer upserts deterministic IDs in batches. Indexes cover competition and edition, team history, roster lookup, canonical identity, and eligible positions. A server-side indexed catalog handles repeated dice and eligibility checks. Responses contain the active squad and room data.

The `rooms` collection stores each room as one bounded aggregate with its participants, draft, lineups, and bracket. The server compares the room ID and revision in every atomic replacement, including the last pick and the generated bracket. MongoDB views `participants`, `draft_states`, `match_results`, and `tournament_results` provide independent read access over that state.

The server issues random 256-bit guest credentials and stores their SHA-256 digests with room memberships. The browser stores the credential for refresh and reconnect. STOMP subscriptions require room membership. Room changes and countdown expiry trigger an update signal, and clients retrieve the authenticated snapshot. Absolute server deadlines and the room revision let clients recover after a disconnect or a backend restart without changing the active participant.
