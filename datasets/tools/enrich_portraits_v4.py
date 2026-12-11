"""Build the licensed portrait cache independently of the game server."""

import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
from hashlib import sha256
from html import unescape
from io import BytesIO
import json
from pathlib import Path
import re
import threading
import time
from urllib.error import HTTPError
from urllib.parse import urlencode, unquote, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener, urlopen

import cv2
import numpy as np
from PIL import Image, ImageOps


ROOT = Path(__file__).resolve().parents[1]
LOCAL_ASSETS = ROOT.parent / "frontend/public/portraits"
MAX_BYTES = 8 * 1024 * 1024
Image.MAX_IMAGE_PIXELS = 24_000_000
cv2.setNumThreads(1)
DETECTOR = threading.local()
IDENTITIES = {
    "wikidata_P18_exact_DOB", "existing_Wikimedia_reference",
    "known_Wikipedia_article_free_pageimage", "curated_portrait", "curated_closeup",
}
CC_LICENSE = re.compile(r"https://creativecommons\.org/(?:licenses/by(?:-sa)?/[1-4]\.[015]|publicdomain/(?:zero|mark)/1\.0)(?:/|$)")


def load(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def commons_media(url):
    parsed = urlsplit(url or "")
    return (parsed.scheme == "https" and parsed.netloc in {"upload.wikimedia.org", "thumb.wikimedia.org"}
            and parsed.path.startswith("/wikipedia/commons/"))


class CommonsRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not commons_media(newurl):
            raise ValueError("Unapproved redirect")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(candidate):
    for url in dict.fromkeys((candidate.get("url"), candidate.get("originalUrl"))):
        if not commons_media(url):
            continue
        request = Request(url, headers={"User-Agent": "FootballVerse/1.0 (licensed historical portrait cache)"})
        try:
            with build_opener(CommonsRedirect()).open(request, timeout=9) as response:
                payload = response.read(MAX_BYTES + 1)
            if len(payload) <= MAX_BYTES:
                return payload
        except OSError:
            continue
    raise ValueError("download failed")


def rights_ok(candidate):
    source = urlsplit(candidate.get("rightsPage") or "")
    title = unquote(source.path.removeprefix("/wiki/File:"))
    license_url = candidate.get("licenseUrl") or ""
    return (candidate.get("licenseStatus") == "commons_metadata_checked"
            and candidate.get("identitySource") in IDENTITIES
            and source.scheme == "https" and source.netloc == "commons.wikimedia.org"
            and source.path.startswith("/wiki/File:") and bool(title)
            and (candidate.get("license") == "Public domain" or (
                CC_LICENSE.match(license_url) and bool(candidate.get("author"))))
            and commons_media(candidate.get("url")))


def gray(image):
    return cv2.cvtColor(np.asarray(image), cv2.COLOR_RGB2GRAY)


def detect(image):
    if not hasattr(DETECTOR, "cascade"):
        DETECTOR.cascade = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_alt2.xml")
    scaled = image.copy()
    scaled.thumbnail((640, 640))
    faces = DETECTOR.cascade.detectMultiScale(cv2.equalizeHist(gray(scaled)), 1.1, 5, minSize=(22, 22))
    ratio = image.width / scaled.width
    return [tuple(round(int(v) * ratio) for v in face) for face in faces]


def square_box(image, x, y, width, height, padding=1):
    size = min(image.width, image.height, round(max(width, height) * padding))
    left = max(0, min(image.width - size, round(x + width / 2 - size / 2)))
    top = max(0, min(image.height - size, round(y + height / 2 - size / 2)))
    return left, top, left + size, top + size


def crop_image(image, candidate):
    hint = candidate.get("crop")
    reviewed = candidate.get("portraitQuality") == "face_reviewed_crop"
    if hint and hint.get("unit") == "normalized":
        x, y, width, height = (hint[key] for key in ("x", "y", "width", "height"))
        if min(x, y) < 0 or min(width, height) <= 0 or x + width > 1.001 or y + height > 1.001:
            raise ValueError("invalid crop")
        dimensions = (x * image.width, y * image.height, width * image.width, height * image.height)
        bounds = square_box(image, *dimensions)
        portrait = image.crop(bounds)
        visible = len(detect(portrait))
        if visible == 0 and not reviewed:
            padded = square_box(image, *dimensions, padding=1.35)
            faces = detect(image.crop(padded))
            if len(faces) == 1:
                fx, fy, fw, fh = faces[0]
                cx, cy = padded[0] + fx + fw / 2, padded[1] + fy + fh / 2
                visible = int(bounds[0] <= cx < bounds[2] and bounds[1] <= cy < bounds[3])
        if visible != 1 and not reviewed:
            raise ValueError("crop does not isolate one face")
        if reviewed and visible > 1:
            raise ValueError("multiple faces in reviewed crop")
    else:
        if re.search(r"team photo|team lineup|squad photo|team group|team photograph", candidate["fileName"], re.I):
            raise ValueError("group photo")
        faces = detect(image)
        if len(faces) != 1 or min(faces[0][2:]) < 28:
            raise ValueError("no isolated face")
        portrait = image.crop(square_box(image, *faces[0], padding=1.85))
    if portrait.width < 56:
        raise ValueError("crop too small")
    detail = gray(portrait.resize((96, 96), Image.Resampling.LANCZOS))
    if cv2.Laplacian(detail, cv2.CV_64F).var() < 32:
        raise ValueError("blurry crop")
    return portrait


def cache_candidate(player, cache):
    for candidate in player["candidates"]:
        try:
            image = ImageOps.exif_transpose(Image.open(BytesIO(fetch(candidate)))).convert("RGB")
            portrait = crop_image(image, candidate)
            result = BytesIO()
            portrait.resize((144, 144), Image.Resampling.LANCZOS).save(result, "WEBP", quality=85, method=4)
            content = result.getvalue()
            identifier = player["canonicalPlayerId"]
            asset = sha256(identifier.encode() + content).hexdigest()[:24] + ".webp"
            (cache / asset).write_bytes(content)
            entry = {field: candidate.get(field) for field in
                     ("fileName", "rightsPage", "license", "licenseUrl", "author", "identitySource", "crop")}
            entry.update(asset=asset, name=player["name"], playerIds=player["playerIds"],
                         quality=3 if candidate.get("portraitQuality") == "face_reviewed_crop" else 2,
                         modification="Centered square crop and resize to 144×144 WebP")
            return identifier, entry
        except (OSError, ValueError, KeyError, TypeError, Image.DecompressionBombError):
            continue
    return player["canonicalPlayerId"], None


def atomic_text(path, value):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(value, encoding="utf-8")
    temporary.replace(path)


def publish(cache, entries):
    blocks = ["FootballVerse portraits\nEach cached image is cropped or resized as described below.\n"]
    for entry in sorted(entries.values(), key=lambda p: p["name"] or ""):
        blocks.append("\n".join(str(value) for value in (
            entry.get("name"), entry.get("fileName"), entry.get("author"), entry.get("rightsPage"),
            entry.get("license"), entry.get("licenseUrl"), entry.get("modification")) if value))
    atomic_text(cache / "credits.txt", "\n\n".join(blocks) + "\n")
    atomic_text(cache / "index.json", json.dumps(entries, ensure_ascii=False, indent=2) + "\n")


def prioritized_players(players):
    alias_map = {}
    for player in players:
        for alias in {player["canonicalPlayerId"], *player["playerIds"]}:
            if alias in alias_map and alias_map[alias] != player["canonicalPlayerId"]:
                raise ValueError(f"Ambiguous player ID: {alias}")
            alias_map[alias] = player["canonicalPlayerId"]
    peak = defaultdict(int)
    for filename in ("FootballVerse_WorldCup_1970-2026.json", "FootballVerse_UCL_EuropeanCup_1970-2026.json"):
        for record in load(ROOT / filename):
            identifier = alias_map.get(record["playerId"])
            peak[identifier] = max(peak[identifier], record["rating"])
    return sorted(players, key=lambda p: (
        (p.get("profilePicture") or {}).get("portraitQuality") == "face_reviewed_crop",
        peak[p["canonicalPlayerId"]], p["recordCount"]), reverse=True)


def select_jobs(players):
    owners = defaultdict(set)
    for player in players:
        pictures = [player.get("profilePicture"), *player.get("alternativePictures", [])]
        player["candidates"] = [p for p in pictures if p and rights_ok(p)]
        for candidate in player["candidates"]:
            owners[unquote(candidate["rightsPage"]).replace("_", " ")].add(player["canonicalPlayerId"])
    for player in players:
        player["candidates"] = [p for p in player["candidates"]
                                if len(owners[unquote(p["rightsPage"]).replace("_", " ")]) == 1]
        player["candidates"].sort(key=lambda p: (
            p.get("portraitQuality") == "face_reviewed_crop", bool(p.get("crop"))), reverse=True)
    return [p for p in players if p["candidates"]]


def metadata_batch(titles):
    query = urlencode({
        "action": "query", "format": "json", "formatversion": 2, "redirects": 1,
        "prop": "imageinfo", "iiprop": "url|mime|extmetadata", "iiurlwidth": 330,
        "iiextmetadatafilter": "LicenseShortName|LicenseUrl|Artist|Attribution|Restrictions|Copyrighted",
        "titles": "|".join(titles),
    })
    request = Request("https://commons.wikimedia.org/w/api.php?" + query,
                      headers={"User-Agent": "FootballVerse/1.0 (portrait license verification)"})
    for attempt in range(4):
        try:
            with urlopen(request, timeout=18) as response:
                data = json.load(response)["query"]
            break
        except (OSError, KeyError, ValueError) as error:
            if isinstance(error, HTTPError) and error.code not in {429, 500, 502, 503, 504}:
                print(f"Skipped Commons batch (HTTP {error.code})", flush=True)
                return {}
            if attempt == 3:
                print(f"Skipped Commons batch after retries ({type(error).__name__})", flush=True)
                return {}
            retry_after = error.headers.get("Retry-After", "") if isinstance(error, HTTPError) else ""
            delay = int(retry_after) if retry_after.isdigit() else 2 ** (attempt + 1)
            time.sleep(min(45, max(2, delay)))
    names = {item["from"]: item["to"] for key in ("normalized", "redirects") for item in data.get(key, [])}
    images = {page["title"]: page["imageinfo"][0] for page in data["pages"] if page.get("imageinfo")}
    results = {}
    for title in titles:
        resolved = title
        for _ in range(8):
            if resolved not in names:
                break
            resolved = names[resolved]
        photo = images.get(resolved)
        if not photo or photo.get("mime") not in {"image/jpeg", "image/png", "image/webp"}:
            continue
        meta = photo.get("extmetadata", {})

        def text(key):
            return unescape(re.sub(r"<[^>]*>", " ", meta.get(key, {}).get("value", ""))).strip()

        if text("Restrictions"):
            continue
        license_name = text("LicenseShortName")
        if license_name == "Public domain" and text("Copyrighted") != "False":
            continue
        results[title] = {
            "url": photo.get("thumburl") or photo.get("url"),
            "originalUrl": photo.get("url"), "fileName": resolved.removeprefix("File:"),
            "rightsPage": photo.get("descriptionurl"), "license": license_name,
            "licenseUrl": re.sub(r"^http:", "https:", text("LicenseUrl")),
            "author": text("Attribution") or text("Artist"), "licenseStatus": "commons_metadata_checked",
        }
    return results


def discover_jobs(players, entries):
    by_title = defaultdict(dict)
    known = defaultdict(set)
    for player in players:
        for picture in player["candidates"]:
            known[picture["fileName"].replace("_", " ")].add(player["canonicalPlayerId"])
    for identifier, entry in entries.items():
        known[entry["fileName"].replace("_", " ")].add(identifier)
    for player in players:
        identifier = player["canonicalPlayerId"]
        if identifier in entries:
            continue
        already_checked = {item["fileName"].replace("_", " ") for item in player["candidates"]}
        for ref in player.get("referenceOnlyCandidates", []):
            if ref.get("identitySource") not in {"wikidata_P18_exact_DOB", "known_Wikipedia_article_free_pageimage"}:
                continue
            title = ref["fileName"].replace("_", " ")
            if title not in already_checked:
                by_title["File:" + title][identifier] = ref["identitySource"]
    titles = [title for title, owners in by_title.items()
              if len(known[title.removeprefix("File:")] | owners.keys()) == 1]
    batches = [titles[index:index + 40] for index in range(0, len(titles), 40)]
    verified = []
    print(f"Checking Commons reuse terms for {len(titles)} unresolved references", flush=True)
    for number, titles_in_batch in enumerate(batches, 1):
        for title, item in metadata_batch(titles_in_batch).items():
            (identifier, identity), = by_title[title].items()
            item["identitySource"] = identity
            if rights_ok(item):
                known[item["fileName"].replace("_", " ")].add(identifier)
                verified.append((identifier, item))
        if number % 5 == 0:
            print(f"Checked Commons license batch {number}/{len(batches)}", flush=True)
        time.sleep(.4)
    candidates = defaultdict(list)
    for identifier, item in verified:
        if len(known[item["fileName"].replace("_", " ")]) == 1:
            candidates[identifier].append(item)
    jobs = [{**p, "candidates": candidates[p["canonicalPlayerId"]]} for p in players
            if candidates[p["canonicalPlayerId"]]]
    return jobs


def process(jobs, entries, args):
    print(f"Processing {len(jobs)} players with licensed candidates; {len(entries)} already cached", flush=True)
    with ThreadPoolExecutor(max_workers=args.workers) as executor:
        futures = [executor.submit(cache_candidate, player, args.cache) for player in jobs]
        for count, future in enumerate(as_completed(futures), 1):
            identifier, entry = future.result()
            if entry:
                entries[identifier] = entry
            if count % 25 == 0:
                publish(args.cache, entries)
                print(f"Reviewed {count}/{len(jobs)}; {len(entries)} cached", flush=True)
    publish(args.cache, entries)
    print(f"Completed {len(jobs)} candidates; {len(entries)} portraits cached", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=ROOT / "portraits-v4")
    parser.add_argument("--workers", type=int, default=8)
    parser.add_argument("--limit", type=int, help="Limit the run to a quick high-priority sample")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--discover", action="store_true", help="Verify and process unresolved Commons references")
    modes.add_argument("--discover-only", action="store_true", help="Resume at unresolved Commons references")
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    archive = load(ROOT / "FootballVerse_PlayerPortraits_v4.json")
    if archive["schemaVersion"] != "4.0":
        raise ValueError("Unexpected portrait dataset version")
    manifest = args.cache / "index.json"
    existing = load(manifest) if manifest.is_file() else {}
    entries = {key: row for key, row in existing.items() if (args.cache / row["asset"]).is_file()}
    players = prioritized_players(archive["players"])
    jobs = [p for p in select_jobs(players) if p["canonicalPlayerId"] not in entries]
    if not args.discover_only:
        process(jobs[:args.limit], entries, args)
    if args.discover or args.discover_only:
        process(discover_jobs(players, entries), entries, args)


if __name__ == "__main__":
    main()
