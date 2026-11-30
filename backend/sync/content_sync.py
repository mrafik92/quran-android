"""Keep the content backend's copy of a Quran Foundation tafsir current through Content Sync.

Run by .github/workflows/content-sync.yml. It reads the tafsir with the server app's credentials, lays it out one
surah at a time the way the app reads it, and uploads the surahs that changed to the Worker in backend/worker.
The tafsir's text is never printed and never written to disk: Quran Foundation's terms treat content in a public
repository, its build artifacts or its logs as redistribution. See "Content backend" in AGENTS.md.
"""
import base64
import hashlib
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from xml.etree import ElementTree

HOSTS = {
    "prelive": ("https://prelive-oauth2.quran.foundation", "https://apis-prelive.quran.foundation/content"),
    "production": ("https://oauth2.quran.foundation", "https://apis.quran.foundation/content"),
}
APP_ID = "io.github.mrafik92.quran"
ROOT = Path(__file__).resolve().parents[2]


def surah_counts():
    """The number of ayat in each surah, from the app's own metadata."""
    surahs = ElementTree.parse(ROOT / "app/src/main/assets/quran-data.xml").findall("./suras/sura")
    counts = {int(s.attrib["index"]): int(s.attrib["ayas"]) for s in surahs}
    assert len(counts) == 114 and sum(counts.values()) == 6236
    return counts


def parse_key(key):
    surah, ayah = key.split(":")
    return int(surah), int(ayah)


def verse_range(row, counts):
    """Every (surah, ayah) a row covers, in order. A row names its range by its first and last verse keys."""
    first = parse_key(row.get("group_verse_key_from") or row["verse_key"])
    last = parse_key(row.get("group_verse_key_to") or row["verse_key"])
    if first > last or first[0] not in counts or last[0] not in counts:
        raise ValueError(f"Row {row.get('id')} has the range {first} to {last}")
    if not 1 <= first[1] <= counts[first[0]] or not 1 <= last[1] <= counts[last[0]]:
        raise ValueError(f"Row {row.get('id')} names an ayah outside its surah")
    verses = []
    for surah in range(first[0], last[0] + 1):
        start = first[1] if surah == first[0] else 1
        end = last[1] if surah == last[0] else counts[surah]
        verses.extend((surah, ayah) for ayah in range(start, end + 1))
    return verses


def chapters_from_rows(rows, counts):
    """Lays a tafsir's rows out by surah, as the app reads a surah's notes.

    Quran Foundation's rule for a verse is the row with non-empty text whose range contains the verse, and no row
    means the tafsir has no entry there. Where the text sits within a range differs between tafsirs. The app
    expects a commentary on several ayat with the first of them and an empty text for the rest, so each surah
    comes out that way whatever the source layout, and ayat with no entry are left out.
    """
    covering = {}
    for row in rows:
        if not (row.get("text") or "").strip():
            continue
        verses = verse_range(row, counts)
        for verse in verses:
            # The narrowest range wins where two rows cover a verse, then the lower row id, to stay deterministic.
            rank = (len(verses), row.get("id", 0))
            if verse not in covering or rank < covering[verse][0]:
                covering[verse] = (rank, row)
    chapters = {}
    for surah, ayah in sorted(covering):
        row = covering[(surah, ayah)][1]
        previous = covering.get((surah, ayah - 1))
        repeats = previous is not None and previous[1] is row
        chapters.setdefault(surah, []).append({"verse_key": f"{surah}:{ayah}", "text": "" if repeats else row["text"]})
    return chapters


def chapter_document(tafsir, surah, rows):
    body = {"resource_id": tafsir, "chapter": surah, "rows": rows}
    return json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


def plan(mutations, tafsir, has_token):
    """What a sync run asks for: "delete", "replace" with a full copy, or "keep".

    A row change is answered with a full copy as well. A full copy is the tafsir's current rows, so it always
    ends in the same state as applying the row changes one by one, and a surah's layout depends on its neighbours.
    """
    ours = [m for m in mutations if m.get("resource_group") == "tafsirs" and int(m.get("resource_id", -1)) == tafsir]
    if not has_token and not ours:
        # A first sync always announces the resource. Without that, it is not published in this environment.
        raise RuntimeError(f"The first sync returned nothing for tafsirs:{tafsir}")
    action = "keep"
    for mutation in sorted(ours, key=lambda m: m.get("sequence", 0)):
        kind = mutation["type"]
        if kind == "RESOURCE_DELETE":
            action = "delete"
        elif kind in ("RESOURCE_CREATE", "RESOURCE_INVALIDATE", "ROW_CREATE", "ROW_UPDATE", "ROW_DELETE"):
            action = "replace"
        elif kind != "RESOURCE_UPDATE":
            raise RuntimeError(f"Unknown change type {kind}")
    return action


class Http:
    """JSON over HTTPS. Errors name the status and the address, and never the response body."""

    def request(self, method, url, headers=None, body=None, missing_ok=False):
        request = urllib.request.Request(url, data=body, method=method, headers=headers or {})
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code == 404 and missing_ok:
                return None
            raise RuntimeError(f"{method} {url.split('?')[0]} answered {error.code}") from None

    def json(self, method, url, headers=None, body=None, missing_ok=False):
        data = self.request(method, url, headers, body, missing_ok)
        return None if data is None else json.loads(data)


def access_token(http, auth_base, client_id, client_secret, scope):
    basic = base64.b64encode(f"{client_id}:{client_secret}".encode()).decode()
    form = urllib.parse.urlencode({"grant_type": "client_credentials", "scope": scope}).encode()
    headers = {"Authorization": f"Basic {basic}", "Content-Type": "application/x-www-form-urlencoded"}
    return http.json("POST", f"{auth_base}/oauth2/token", headers, form)["access_token"]


def changes(http, api_base, headers, tafsir, sync_token):
    """Every change since the stored token, or the first sync without one, and the token for next time."""
    query = {"resources": f"tafsirs:{tafsir}", "per_page": "100"}
    query.update({"sync_token": sync_token} if sync_token else {"bootstrap": "true"})
    url = f"{api_base}/api/v4/resources/sync?{urllib.parse.urlencode(query)}"
    mutations = []
    while True:
        page = http.json("GET", url, headers)["sync"]
        mutations.extend(page.get("mutations") or [])
        if not page.get("has_more"):
            return mutations, page["next_sync_token"]
        url = api_base + page["next_page_url"]


def run(http, env, now=None):
    """Syncs every tafsir named in TAFSIR_IDS. One that fails doesn't stop the others, and fails the run at the end."""
    environment = env.get("QF_ENV", "prelive")
    auth_base, api_base = HOSTS[environment]
    tafsirs = [int(value) for value in env.get("TAFSIR_IDS", "14").split(",") if value.strip()]
    now = now or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    scope = env.get("QF_SCOPE", "content.sync.read")
    token = access_token(http, auth_base, env["QF_CLIENT_ID"], env["QF_CLIENT_SECRET"], scope)
    quran = {"x-auth-token": token, "x-client-id": env["QF_CLIENT_ID"]}

    actions, failures = {}, []
    for tafsir in tafsirs:
        try:
            actions[tafsir] = sync_tafsir(http, env, environment, api_base, quran, tafsir, now)
        except Exception as error:
            print(f"{environment} tafsirs:{tafsir}: failed: {error}")
            failures.append(tafsir)
    if failures:
        raise RuntimeError("tafsirs " + ", ".join(map(str, failures)) + " did not sync")
    return actions


def sync_tafsir(http, env, environment, api_base, quran, tafsir, now):
    """One tafsir's sync. Each keeps its own token, since a token belongs to the resource filter it was issued for."""
    backend = env["CONTENT_BASE_URL"].rstrip("/")
    admin = {"Authorization": f"Bearer {env['CONTENT_UPLOAD_TOKEN']}"}
    state_url = f"{backend}/v1/admin/state/tafsirs-{tafsir}-{environment}"

    state = http.json("GET", state_url, admin, missing_ok=True) or {}
    manifest = http.json("GET", f"{backend}/v1/tafsirs/{tafsir}", {"x-app-id": APP_ID}, missing_ok=True) or {}
    if manifest.get("environment") not in (None, environment):
        # Test content covers two surahs, so it must never replace the real tafsir by accident.
        if env.get("CONTENT_REPLACE_ENVIRONMENT") != "true":
            raise RuntimeError(f"The backend holds {manifest['environment']} content; this run is {environment}")
        state = {}
    stored = manifest.get("chapters") or {}

    mutations, next_token = changes(http, api_base, quran, tafsir, state.get("sync_token"))
    action = plan(mutations, tafsir, bool(state.get("sync_token")))
    print(f"{environment} tafsirs:{tafsir}: {len(mutations)} changes, action: {action}")

    hashes = dict(stored)
    if action == "replace":
        snapshot = http.json("GET", f"{api_base}/api/v4/resources/snapshots/tafsirs/{tafsir}", quran)
        chapters = chapters_from_rows(snapshot["records"], surah_counts())
        hashes = {}
        for surah, rows in sorted(chapters.items()):
            document = chapter_document(tafsir, surah, rows)
            hashes[str(surah)] = hashlib.sha256(document).hexdigest()
            if stored.get(str(surah)) != hashes[str(surah)]:
                headers = {**admin, "Content-Type": "application/json", "x-content-sha256": hashes[str(surah)]}
                http.request("PUT", f"{backend}/v1/admin/tafsirs/{tafsir}/chapters/{surah}", headers, document)
        manifest["sync_sequence"] = snapshot.get("sync_sequence")
        manifest["synced_at"] = now
        changed = sum(1 for surah in hashes if stored.get(surah) != hashes[surah])
        print(f"{len(hashes)} surahs in the full copy, {changed} uploaded")
    elif action == "delete":
        hashes = {}
        manifest["synced_at"] = now
    for surah in sorted(set(stored) - set(hashes), key=int):
        http.request("DELETE", f"{backend}/v1/admin/tafsirs/{tafsir}/chapters/{surah}", admin)

    manifest.update({
        "resource_group": "tafsirs", "resource_id": tafsir, "environment": environment,
        "checked_at": now, "chapters": hashes,
    })
    body = json.dumps(manifest, separators=(",", ":")).encode()
    headers = {**admin, "Content-Type": "application/json", "x-content-sha256": hashlib.sha256(body).hexdigest()}
    http.request("PUT", f"{backend}/v1/admin/tafsirs/{tafsir}/manifest", headers, body)
    # The token is stored last, so a run that stops halfway is repeated in full by the next one.
    state_body = json.dumps({"sync_token": next_token}).encode()
    http.request("PUT", state_url, {**admin, "Content-Type": "application/json"}, state_body)
    return action


if __name__ == "__main__":
    try:
        run(Http(), os.environ)
    except Exception as error:
        # The message only, since a traceback could carry rows of the tafsir into the public log.
        sys.exit(f"Content sync failed: {error}")
