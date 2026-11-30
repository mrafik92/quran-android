import hashlib
import json
import unittest

import content_sync
from content_sync import chapter_document, chapters_from_rows, plan, run

COUNTS = content_sync.surah_counts()


def row(row_id, key, text, first=None, last=None):
    return {"id": row_id, "verse_key": key, "group_verse_key_from": first or key, "group_verse_key_to": last or key, "text": text}


class Layout(unittest.TestCase):
    def test_a_range_shows_its_text_once_and_the_rest_point_back(self):
        chapters = chapters_from_rows([row(1, "108:1", "<p>a</p>", "108:1", "108:3")], COUNTS)
        self.assertEqual(chapters, {108: [
            {"verse_key": "108:1", "text": "<p>a</p>"},
            {"verse_key": "108:2", "text": ""},
            {"verse_key": "108:3", "text": ""},
        ]})

    def test_text_kept_on_the_last_verse_of_a_range_moves_to_the_first(self):
        rows = [row(n, f"1:{n}", "", "1:1", "1:7") for n in range(1, 7)] + [row(7, "1:7", "<p>all</p>", "1:1", "1:7")]
        chapter = chapters_from_rows(rows, COUNTS)[1]
        self.assertEqual([r["text"] for r in chapter], ["<p>all</p>"] + [""] * 6)

    def test_verses_with_no_entry_are_left_out_and_split_a_run(self):
        rows = [row(1, "86:15", "<p>x</p>"), row(2, "86:17", "<p>y</p>"), row(3, "86:16", "  ")]
        self.assertEqual([r["verse_key"] for r in chapters_from_rows(rows, COUNTS)[86]], ["86:15", "86:17"])

    def test_two_single_verse_rows_with_the_same_text_both_keep_it(self):
        rows = [row(1, "2:3", "<p>same</p>"), row(2, "2:4", "<p>same</p>")]
        self.assertEqual([r["text"] for r in chapters_from_rows(rows, COUNTS)[2]], ["<p>same</p>", "<p>same</p>"])

    def test_the_narrowest_row_wins_where_two_cover_a_verse(self):
        rows = [row(1, "2:1", "<p>wide</p>", "2:1", "2:3"), row(2, "2:2", "<p>narrow</p>")]
        self.assertEqual(chapters_from_rows(rows, COUNTS)[2], [
            {"verse_key": "2:1", "text": "<p>wide</p>"},
            {"verse_key": "2:2", "text": "<p>narrow</p>"},
            {"verse_key": "2:3", "text": "<p>wide</p>"},
        ])

    def test_a_range_across_two_surahs_starts_again_in_the_second(self):
        chapters = chapters_from_rows([row(1, "113:5", "<p>z</p>", "113:5", "114:2")], COUNTS)
        self.assertEqual(chapters[113], [{"verse_key": "113:5", "text": "<p>z</p>"}])
        self.assertEqual(chapters[114], [{"verse_key": "114:1", "text": "<p>z</p>"}, {"verse_key": "114:2", "text": ""}])

    def test_a_row_naming_an_ayah_outside_its_surah_stops_the_sync(self):
        with self.assertRaises(ValueError):
            chapters_from_rows([row(1, "108:4", "<p>a</p>")], COUNTS)
        with self.assertRaises(ValueError):
            chapters_from_rows([row(1, "2:5", "<p>a</p>", "2:5", "2:3")], COUNTS)

    def test_the_text_is_stored_exactly_as_received(self):
        text = '<p class="x">نصّ “quoted” &amp; more</p>\n<p>second</p>'
        document = json.loads(chapter_document(14, 1, chapters_from_rows([row(1, "1:1", text)], COUNTS)[1]))
        self.assertEqual(document, {"resource_id": 14, "chapter": 1, "rows": [{"verse_key": "1:1", "text": text}]})


class Plan(unittest.TestCase):
    def change(self, kind, sequence=1, group="tafsirs", resource=14):
        return {"type": kind, "sequence": sequence, "resource_group": group, "resource_id": resource}

    def test_changes(self):
        self.assertEqual(plan([self.change("RESOURCE_CREATE")], 14, False), "replace")
        self.assertEqual(plan([], 14, True), "keep")
        self.assertEqual(plan([self.change("RESOURCE_UPDATE")], 14, True), "keep")
        self.assertEqual(plan([self.change("ROW_UPDATE")], 14, True), "replace")
        self.assertEqual(plan([self.change("ROW_DELETE")], 14, True), "replace")
        self.assertEqual(plan([self.change("RESOURCE_INVALIDATE")], 14, True), "replace")
        self.assertEqual(plan([self.change("RESOURCE_DELETE")], 14, True), "delete")

    def test_the_latest_change_decides(self):
        restored = [self.change("RESOURCE_DELETE", 1), self.change("RESOURCE_CREATE", 2)]
        self.assertEqual(plan(list(reversed(restored)), 14, True), "replace")
        self.assertEqual(plan([self.change("ROW_UPDATE", 1), self.change("RESOURCE_DELETE", 2)], 14, True), "delete")

    def test_other_resources_are_ignored_and_surprises_stop_the_sync(self):
        self.assertEqual(plan([self.change("RESOURCE_DELETE", resource=15)], 14, True), "keep")
        with self.assertRaises(RuntimeError):
            plan([], 14, False)
        with self.assertRaises(RuntimeError):
            plan([self.change("SOMETHING_NEW")], 14, True)


class FakeHttp:
    """Quran Foundation and the Worker, in memory."""

    def __init__(self, rows, mutations, store=None):
        self.rows, self.mutations, self.store, self.calls, self.broken = rows, mutations, store or {}, [], set()

    def request(self, method, url, headers=None, body=None, missing_ok=False):
        self.calls.append((method, url.split("?")[0]))
        path = url.split("workers.example", 1)[-1]
        if "workers.example" in url:
            if method == "GET":
                if path not in self.store and "/admin/" not in path:
                    path = path.replace("/v1/", "/v1/admin/") + "/manifest"
                if path not in self.store:
                    if missing_ok:
                        return None
                    raise RuntimeError("404")
                return self.store[path]
            if method == "PUT":
                assert headers["Authorization"] == "Bearer upload"
                self.store[path] = body
            if method == "DELETE":
                self.store.pop(path, None)
            return b""
        if url.endswith("/oauth2/token"):
            assert headers["Authorization"].startswith("Basic ") and b"scope=content.sync.read" in body
            return b'{"access_token":"access"}'
        assert headers == {"x-auth-token": "access", "x-client-id": "client"}
        if "/resources/sync" in url:
            tafsir = int(url.split("tafsirs%3A", 1)[1].split("&", 1)[0])
            mutations = [{**m, "resource_id": tafsir} for m in self.mutations]
            page = {"has_more": False, "next_page_url": None, "next_sync_token": "token-2", "mutations": mutations}
            return json.dumps({"sync": page}).encode()
        if "/resources/snapshots/tafsirs/" in url:
            tafsir = int(url.rsplit("/", 1)[1])
            if tafsir in self.broken:
                raise RuntimeError(f"GET snapshot answered 500")
            return json.dumps({"sync_sequence": 9, "records": self.rows}).encode()
        raise AssertionError(url)

    def json(self, method, url, headers=None, body=None, missing_ok=False):
        data = self.request(method, url, headers, body, missing_ok)
        return None if data is None else json.loads(data)


ENV = {
    "QF_ENV": "production", "QF_CLIENT_ID": "client", "QF_CLIENT_SECRET": "secret",
    "CONTENT_BASE_URL": "https://content.workers.example/", "CONTENT_UPLOAD_TOKEN": "upload",
}
CREATE = [{"type": "RESOURCE_CREATE", "sequence": 1, "resource_group": "tafsirs", "resource_id": 14}]
ADMIN = "/v1/admin/tafsirs/14"


class Run(unittest.TestCase):
    def test_a_first_sync_uploads_every_surah_then_the_manifest_then_the_token(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>"), row(2, "2:1", "<p>b</p>", "2:1", "2:2")], CREATE)
        self.assertEqual(run(http, ENV, now="2026-11-30T00:00:00Z"), {14: "replace"})

        first = json.loads(http.store[f"{ADMIN}/chapters/1"])
        self.assertEqual(first["rows"], [{"verse_key": "1:1", "text": "<p>a</p>"}])
        manifest = json.loads(http.store[f"{ADMIN}/manifest"])
        self.assertEqual(manifest["chapters"]["1"], hashlib.sha256(http.store[f"{ADMIN}/chapters/1"]).hexdigest())
        self.assertEqual((manifest["environment"], manifest["synced_at"], manifest["sync_sequence"]), ("production", "2026-11-30T00:00:00Z", 9))
        self.assertEqual(json.loads(http.store["/v1/admin/state/tafsirs-14-production"]), {"sync_token": "token-2"})
        writes = [path.rsplit("/v1/admin/", 1)[1] for method, path in http.calls if method == "PUT"]
        self.assertEqual(writes, ["tafsirs/14/chapters/1", "tafsirs/14/chapters/2", "tafsirs/14/manifest", "state/tafsirs-14-production"])

    def test_a_later_sync_uploads_only_what_changed_and_removes_what_is_gone(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>"), row(2, "2:1", "<p>b</p>")], CREATE)
        run(http, ENV, now="2026-11-30T00:00:00Z")
        http.calls.clear()
        http.rows = [row(1, "1:1", "<p>a</p>"), row(3, "3:1", "<p>new</p>")]
        http.mutations = [{"type": "ROW_UPDATE", "sequence": 2, "resource_group": "tafsirs", "resource_id": 14}]
        self.assertEqual(run(http, ENV, now="2026-12-01T00:00:00Z"), {14: "replace"})

        changed = [(method, path.rsplit("/chapters/", 1)[1]) for method, path in http.calls if "/chapters/" in path]
        self.assertEqual(changed, [("PUT", "3"), ("DELETE", "2")])
        self.assertEqual(sorted(json.loads(http.store[f"{ADMIN}/manifest"])["chapters"]), ["1", "3"])

    def test_no_changes_only_records_the_check(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>")], CREATE)
        run(http, ENV, now="2026-11-30T00:00:00Z")
        http.calls.clear()
        http.mutations = []
        self.assertEqual(run(http, ENV, now="2026-12-01T00:00:00Z"), {14: "keep"})
        manifest = json.loads(http.store[f"{ADMIN}/manifest"])
        self.assertEqual((manifest["synced_at"], manifest["checked_at"]), ("2026-11-30T00:00:00Z", "2026-12-01T00:00:00Z"))
        self.assertFalse(any("/chapters/" in path or "/snapshots/" in path for _, path in http.calls))

    def test_a_deleted_resource_is_removed_from_the_backend(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>")], CREATE)
        run(http, ENV, now="2026-11-30T00:00:00Z")
        http.mutations = [{"type": "RESOURCE_DELETE", "sequence": 3, "resource_group": "tafsirs", "resource_id": 14}]
        self.assertEqual(run(http, ENV, now="2026-12-01T00:00:00Z"), {14: "delete"})
        self.assertNotIn(f"{ADMIN}/chapters/1", http.store)
        self.assertEqual(json.loads(http.store[f"{ADMIN}/manifest"])["chapters"], {})

    def test_test_content_never_overwrites_production_content(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>")], CREATE)
        run(http, ENV, now="2026-11-30T00:00:00Z")
        with self.assertRaises(RuntimeError):
            run(http, {**ENV, "QF_ENV": "prelive"}, now="2026-12-01T00:00:00Z")
        self.assertEqual(json.loads(http.store[f"{ADMIN}/manifest"])["environment"], "production")

    def test_switching_environment_on_purpose_starts_from_a_full_copy(self):
        http = FakeHttp([row(1, "1:1", "<p>test</p>"), row(2, "2:1", "<p>test</p>")], CREATE)
        run(http, {**ENV, "QF_ENV": "prelive"}, now="2026-11-30T00:00:00Z")
        http.rows = [row(1, "1:1", "<p>real</p>")]
        switched = {**ENV, "CONTENT_REPLACE_ENVIRONMENT": "true"}
        self.assertEqual(run(http, switched, now="2026-12-01T00:00:00Z"), {14: "replace"})
        manifest = json.loads(http.store[f"{ADMIN}/manifest"])
        self.assertEqual((manifest["environment"], sorted(manifest["chapters"])), ("production", ["1"]))
        self.assertNotIn(f"{ADMIN}/chapters/2", http.store)
        self.assertIn("<p>real</p>", http.store[f"{ADMIN}/chapters/1"].decode())

    def test_several_tafsirs_sync_separately_and_one_failure_does_not_stop_the_rest(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>")], CREATE)
        http.broken = {15}
        with self.assertRaises(RuntimeError) as failure:
            run(http, {**ENV, "TAFSIR_IDS": "14, 15,90"}, now="2026-11-30T00:00:00Z")
        self.assertIn("15", str(failure.exception))
        for tafsir, synced in ((14, True), (15, False), (90, True)):
            self.assertEqual(f"/v1/admin/tafsirs/{tafsir}/chapters/1" in http.store, synced)
            self.assertEqual(f"/v1/admin/state/tafsirs-{tafsir}-production" in http.store, synced)
        self.assertEqual(json.loads(http.store["/v1/admin/tafsirs/90/chapters/1"])["resource_id"], 90)
        # One token request serves them all.
        self.assertEqual(sum(1 for _, path in http.calls if path.endswith("/oauth2/token")), 1)

    def test_a_failed_upload_leaves_the_old_token_so_the_next_run_repeats(self):
        http = FakeHttp([row(1, "1:1", "<p>a</p>")], CREATE)
        original = http.request

        def failing(method, url, headers=None, body=None, missing_ok=False):
            if method == "PUT" and url.endswith("/manifest"):
                raise RuntimeError("PUT manifest answered 500")
            return original(method, url, headers, body, missing_ok)

        http.request = failing
        with self.assertRaises(RuntimeError):
            run(http, ENV, now="2026-11-30T00:00:00Z")
        self.assertNotIn("/v1/admin/state/tafsirs-14-production", http.store)


if __name__ == "__main__":
    unittest.main()
