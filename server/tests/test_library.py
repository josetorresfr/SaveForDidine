import io
import json
import os
import time
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from conftest import bearer, token
from PIL import Image
from sqlalchemy import func, select, update

from savefordidine import images, library, worker
from savefordidine.db import Item, Library, Removal, User, session_factory
from savefordidine.text import address_key, normalised, plain


class Person:
    """Someone using the API."""

    def __init__(self, client, sub: str) -> None:
        self.client, self.headers = client, bearer(token(sub=sub))

    def call(self, method: str, path: str, status: int = 200, headers=None, **kwargs):
        r = self.client.request(method, f"/api/v1{path}", headers=self.headers | (headers or {}), **kwargs)
        assert r.status_code == status, (method, path, r.status_code, r.text)
        return r.json() if r.content and r.headers["Content-Type"] == "application/json" else r

    def link(self, url: str = "https://example.org/", id=None, **body):
        return self.call("PUT", f"/items/{id or uuid.uuid4()}", json={"url": url} | body)

    def image(self, data: bytes, status: int = 200, id=None):
        return self.call("PUT", f"/items/{id or uuid.uuid4()}/image", status, content=data)

    def group(self, name: str) -> str:
        return self.call("POST", "/groups", 201, json={"name": name})["id"]

    def items(self, **params) -> list[dict]:
        return self.call("GET", "/items", params=params)["items"]

    def titles(self, **params) -> list[str]:
        return [i["title"] for i in self.items(**params)]

    def batch(self, action: str, *ids: str, **body) -> None:
        self.call("POST", "/items/batch", 204, json={"action": action, "ids": ids} | body)

    def changes(self, since: int = 0, epoch=None) -> dict:
        return self.call("GET", "/changes", params={"since": since} | ({"epoch": epoch} if epoch else {}))


@pytest.fixture
def didine(client):
    return Person(client, "didine")


@pytest.fixture
def jose(client):
    return Person(client, "jose")


def picture(kind="PNG", size=(40, 30), **options) -> bytes:
    out = io.BytesIO()
    Image.new("RGB", size, "pink").save(out, kind, **options)
    return out.getvalue()


# --- Texts and addresses


SHARED = json.loads((Path(__file__).parents[2] / "tests/shared/texts.json").read_text(encoding="utf-8"))


def test_addresses_and_texts_like_the_phone():
    for a, b in SHARED["same_address"]:
        assert address_key(a) == address_key(b), a
    for a, b in SHARED["different_addresses"]:
        assert address_key(a) != address_key(b), a
    for address in [*SHARED["not_addresses"], "https://example.org/" + "a" * 8000]:
        assert normalised(address) is None, address
    for address, expected in SHARED["normalised"]:
        assert normalised(address) == expected
    for text, expected in SHARED["plain"]:
        assert plain(text) == expected


# --- Items


def test_a_link_is_saved_and_listed(didine):
    saved = didine.link("https://example.org/tarte", title=" Tarte ", note="à essayer")
    item = saved["item"]
    assert saved["outcome"] == "created"
    assert (item["title"], item["note"], item["group_id"], item["type"]) == (
        "Tarte",
        "à essayer",
        None,
        "url",
    )
    assert didine.items() == [item]
    assert didine.call("GET", f"/items/{item['id']}") == item


@pytest.mark.parametrize("url", ["not a link", "javascript:alert(1)", "file:///etc/passwd"])
def test_only_web_addresses_are_saved(didine, url):
    r = didine.call("PUT", f"/items/{uuid.uuid4()}", 422, json={"url": url})
    assert r["code"] == "NOT_A_LINK"


def test_sending_twice_saves_once(didine):
    id = str(uuid.uuid4())
    assert didine.link(id=id)["outcome"] == "created"
    assert didine.link(id=id)["outcome"] == "exists"
    data = picture()
    id = str(uuid.uuid4())
    assert didine.image(data, id=id)["outcome"] == "created"
    assert didine.image(data, id=id)["outcome"] == "exists"
    assert len(didine.items()) == 2


def test_a_known_address_is_not_saved_again(didine):
    first = didine.link("https://example.org/a")["item"]
    again = didine.link("https://EXAMPLE.org/a?utm_source=mail", note="vu chez Léa")
    assert (again["outcome"], again["item"]["id"]) == ("exists", first["id"])
    assert again["item"]["note"] == "vu chez Léa", "the new words are not lost"
    assert didine.link("https://example.org/a", note="autre")["item"]["note"] == "vu chez Léa"
    assert len(didine.items()) == 1


def test_a_known_address_comes_back_from_the_trash(didine):
    old = didine.link("https://example.org/a", created_at="2020-01-01T00:00:00Z")["item"]
    didine.link("https://example.org/b")
    didine.batch("delete", old["id"])
    again = didine.link("https://example.org/a")
    assert (again["outcome"], again["item"]["id"]) == ("restored", old["id"])
    assert [i["id"] for i in didine.items()][0] == old["id"], "and moves to the top"


def test_an_item_removed_for_ever_is_not_created_again(didine):
    id = didine.link()["item"]["id"]
    didine.batch("delete", id)
    didine.call("DELETE", "/trash", 204)
    assert didine.call("PUT", f"/items/{id}", 410, json={"url": "https://example.org/"})["code"] == "GONE"
    assert didine.image(picture(), 410, id=id)["code"] == "GONE"


def test_editing(didine):
    group = didine.group("Cuisine")
    item = didine.link(title="Avant", note="note")["item"]
    path = f"/items/{item['id']}"
    changed = didine.call("PATCH", path, json={"title": "Après"})
    assert (changed["title"], changed["note"]) == ("Après", "note")
    assert didine.call("PATCH", path, json={"group_id": group})["group_id"] == group
    assert didine.call("PATCH", path, json={"note": "", "group_id": None})["note"] is None
    assert didine.titles(q="apres") == ["Après"]
    didine.call("PATCH", path, 422, json={"url": "https://other.example/"})


def test_the_latest_change_wins(didine):
    item = didine.link(title="Serveur")["item"]
    path, old = f"/items/{item['id']}", (datetime.now(UTC) - timedelta(hours=1)).isoformat()
    assert didine.call("PATCH", path, json={"title": "Vieux", "changed_at": old})["title"] == "Serveur"
    didine.batch("delete", item["id"], changed_at=old)
    assert didine.titles() == ["Serveur"]
    # a phone one hour late, whose change is in fact the most recent
    clock = {"X-Client-Time": str(int((time.time() - 3600) * 1000))}
    late = {"title": "Téléphone", "changed_at": (datetime.now(UTC) - timedelta(hours=1)).isoformat()}
    assert didine.call("PATCH", path, json=late, headers=clock)["title"] == "Téléphone"


def test_changes_made_on_the_phone_before_sending(didine):
    """Saved offline 2 hours ago, renamed one hour ago, deleted a minute ago, then everything is sent."""

    def ago(**delta) -> str:
        return (datetime.now(UTC) - timedelta(**delta)).isoformat()

    clock = {"X-Client-Time": str(int(time.time() * 1000) - 300)}  # the request took 0.3 s to arrive
    id = didine.image(picture())["item"]["id"]
    with session_factory().begin() as db:
        db.execute(update(Item).values(changed_at=datetime.now(UTC) - timedelta(hours=2)))
    body = {"title": "Renommé", "note": None, "group_id": None, "deleted": False, "changed_at": ago(hours=1)}
    assert didine.call("PATCH", f"/items/{id}", json=body, headers=clock)["title"] == "Renommé"
    body |= {"deleted": True, "changed_at": ago(minutes=1)}
    assert didine.call("PATCH", f"/items/{id}", json=body, headers=clock)["deleted_at"]
    body |= {"deleted": False, "created_at": ago(seconds=1), "changed_at": ago(seconds=1)}
    again = didine.call("PATCH", f"/items/{id}", json=body, headers=clock)
    assert again["deleted_at"] is None and again["created_at"] > ago(seconds=30)
    link = didine.link(created_at=ago(days=1))["item"]
    assert link["changed_at"] == link["created_at"]


def test_a_date_in_the_future_becomes_now(didine):
    item = didine.link(created_at="2999-01-01T00:00:00Z")["item"]
    assert datetime.fromisoformat(item["created_at"]) <= datetime.now(UTC)
    for clock in ("99999999999999999999", "-99999999999999", "x"):
        body = {"url": "https://example.org/x", "created_at": "0001-01-01T00:00:00Z"}
        didine.call("PUT", f"/items/{uuid.uuid4()}", 422, json=body, headers={"X-Client-Time": clock})


def test_filters_pages_and_order(didine):
    group = didine.group("Jardin")
    for n in range(5):
        didine.link(f"https://example.org/{n}", title=str(n), created_at=f"2026-01-0{n + 1}T00:00:00Z")
    didine.image(picture())
    ids = {i["title"]: i["id"] for i in didine.items()}
    didine.batch("move", ids["1"], ids["3"], group_id=group)
    assert didine.titles(type="url") == ["4", "3", "2", "1", "0"]
    assert didine.titles(group=group) == ["3", "1"]
    assert didine.titles(group="inbox", type="url") == ["4", "2", "0"]
    assert len(didine.items(type="image")) == 1
    seen, cursor = [], None
    while True:
        params = {"limit": 2, "type": "url"} | ({"cursor": cursor} if cursor else {})
        page = didine.call("GET", "/items", params=params)
        seen += [i["title"] for i in page["items"]]
        if not (cursor := page["next"]):
            break
    assert seen == ["4", "3", "2", "1", "0"]
    for cursor in ("x", "!!", "eA=="):
        didine.call("GET", "/items", 422, params={"cursor": cursor})


def test_search(didine):
    group = didine.group("Pâtisserie")
    tart = didine.link("https://example.org/citron", title="Tarte meringuée", note="Léa 100%")["item"]["id"]
    didine.link("https://example.org/sauge", title="Tailler_sauge")
    didine.batch("move", tart, group_id=group)
    for words in ("TARTE", "meringuee", "citron", "léa tarte", "patisserie", "patisserie citron", "100%"):
        assert didine.titles(q=words) == ["Tarte meringuée"], words
    assert didine.titles(q="r_s") == ["Tailler_sauge"], "_ is an ordinary character"
    assert didine.titles(q="tarte sauge") == [] == didine.titles(q="%%%")
    assert len(didine.titles(q="  ")) == 2


# --- Images


@pytest.mark.parametrize("kind", ["JPEG", "PNG", "WEBP", "GIF", "AVIF"])
def test_images_are_kept_unchanged(didine, kind):
    data = picture(kind)
    item = didine.image(data)["item"]
    assert item["image"] == {"mime": f"image/{kind.lower()}", "size": len(data), "width": 40, "height": 30}
    r = didine.call("GET", f"/items/{item['id']}/image")
    assert (r.content, r.headers["Content-Type"]) == (data, f"image/{kind.lower()}")
    assert "sandbox" in r.headers["Content-Security-Policy"]
    tag = {"If-None-Match": r.headers["ETag"]}
    assert didine.call("GET", f"/items/{item['id']}/image", 304, headers=tag).content == b""


def test_thumbnails_are_small_upright_and_without_metadata(didine):
    exif = Image.Exif()
    exif[0x0112], exif[0x010F] = 6, "secret camera"
    item = didine.image(picture("JPEG", (3000, 1500), exif=exif))["item"]
    assert (item["image"]["width"], item["image"]["height"]) == (1500, 3000)
    r = didine.call("GET", f"/items/{item['id']}/thumbnail")
    small = Image.open(io.BytesIO(r.content))
    assert (small.format, small.size) == ("WEBP", (320, 640))
    assert b"secret" not in r.content and not small.getexif()


@pytest.mark.parametrize(
    "data",
    [
        b"",
        b"hello",
        b"<svg xmlns='http://www.w3.org/2000/svg'/>",
        picture()[:60],
        picture("BMP"),
        picture("TIFF"),
    ],
)
def test_other_files_are_refused(didine, data):
    assert didine.image(data, 415)["code"] == "IMAGE_NOT_ACCEPTED"
    assert didine.items() == []


def test_too_big_images_are_refused(didine):
    assert didine.image(b"x" * (images.MAX_BYTES + 1), 413)["code"] == "IMAGE_TOO_BIG"
    many_pixels = io.BytesIO()
    Image.new("1", (10_000, 10_000)).save(many_pixels, "PNG")
    assert didine.image(many_pixels.getvalue(), 413)["code"] == "IMAGE_TOO_BIG"
    assert list(images.folder("incoming").iterdir()) == []


# --- Groups


def test_groups(didine):
    a, b, c = (didine.group(n) for n in ("Cuisine", "Jardin", "Maison"))
    item = didine.link()["item"]["id"]
    didine.batch("move", item, group_id=a)
    didine.link("https://example.org/inbox")
    didine.call("PUT", "/groups/order", 204, json={"ids": [c, a]})
    found = didine.call("GET", "/groups")
    assert [(g["name"], g["count"]) for g in found["groups"]] == [
        ("Maison", 0),
        ("Cuisine", 1),
        ("Jardin", 0),
    ]
    assert (found["all"], found["inbox"], found["trash"]) == (2, 1, 0)
    assert didine.call("PATCH", f"/groups/{b}", json={"name": " Au  jardin "})["name"] == "Au jardin"
    didine.call("DELETE", f"/groups/{a}", 204)
    assert didine.call("GET", "/groups")["inbox"] == 2, "its items return to the Inbox"
    assert len(didine.items()) == 2


def test_two_groups_cannot_have_the_same_name(didine, jose):
    a, b = didine.group("Été"), didine.group("Hiver")
    for name in ("Été", " été ", "ÉTÉ"):
        assert didine.call("POST", "/groups", 409, json={"name": name})["code"] == "GROUP_EXISTS"
        didine.call("PATCH", f"/groups/{b}", 409, json={"name": name})
    assert didine.call("PATCH", f"/groups/{a}", json={"name": "ÉTÉ"})["name"] == "ÉTÉ"
    jose.group("Été")
    for name in ("", "  ", "x" * 61, "a\x00b"):
        didine.call("POST", "/groups", 422, json={"name": name})


def test_moving_to_a_group_deleted_since_goes_to_the_inbox(didine):
    group = didine.group("Éphémère")
    item = didine.link(group_id=group)["item"]
    assert item["group_id"] == group
    didine.call("DELETE", f"/groups/{group}", 204)
    assert didine.call("PATCH", f"/items/{item['id']}", json={"group_id": group})["group_id"] is None
    didine.batch("move", item["id"], group_id=group)
    assert didine.items()[0]["group_id"] is None


# --- Trash


def test_trash(didine):
    group = didine.group("Cuisine")
    a = didine.link("https://example.org/a", title="a", group_id=group)["item"]["id"]
    b = didine.link("https://example.org/b", title="b")["item"]["id"]
    didine.batch("delete", a, b, str(uuid.uuid4()))
    assert didine.items() == []
    assert didine.titles(trash=True) == ["b", "a"] or didine.titles(trash=True) == ["a", "b"]
    assert didine.call("GET", "/groups")["trash"] == 2
    didine.batch("restore", a)
    assert didine.items()[0]["group_id"] == group, "back in its group"
    didine.call("DELETE", "/trash", 204)
    assert didine.titles(trash=True) == [] and didine.titles() == ["a"]


def test_items_leave_the_trash_after_30_days(didine):
    a, b = (didine.link(f"https://example.org/{n}", title=n)["item"]["id"] for n in "ab")
    didine.batch("delete", a, b)
    with session_factory().begin() as db:
        old = library.now() - timedelta(days=31)
        db.execute(update(Item).where(Item.id == uuid.UUID(a)).values(deleted_at=old))
    worker.clean_trash()
    assert didine.titles(trash=True) == ["b"]
    assert didine.changes()["removed"] == [{"kind": "item", "id": a}]


def test_files_without_an_item_are_deleted(didine):
    gone, kept = (didine.image(picture())["item"]["id"] for _ in range(2))
    for path in images.folder().iterdir():
        os.utime(path, (0, 0))
    recent = images.folder() / str(uuid.uuid4())
    recent.touch()
    didine.batch("delete", gone)
    worker.clean_files()
    assert images.original(gone).exists(), "still in the Trash"
    didine.call("DELETE", "/trash", 204)
    worker.clean_files()
    assert {p.name for p in images.folder().iterdir()} == {kept, f"{kept}.webp", recent.name}


def test_nothing_is_cleaned_during_a_backup():
    mark = images.folder().parent / "backup-running"
    assert not worker.backup_running()
    mark.touch()
    assert worker.backup_running()
    os.utime(mark, (0, 0))
    assert not worker.backup_running(), "a backup that died long ago"
    mark.unlink()


# --- Separation between people


def test_a_library_is_invisible_to_others(didine, jose):
    group = didine.group("Privé")
    link = didine.link("https://example.org/secret", title="secret", group_id=group)["item"]["id"]
    photo = didine.image(picture())["item"]["id"]
    mine = jose.link("https://example.org/jose")["item"]["id"]
    for id in (link, photo):
        for path in ("", "/image", "/thumbnail"):
            assert jose.call("GET", f"/items/{id}{path}", 404)["code"] == "NOT_FOUND"
        jose.call("PATCH", f"/items/{id}", 404, json={"title": "volé"})
        jose.call("PUT", f"/items/{id}", 404, json={"url": "https://example.org/other"})
        jose.image(picture(), 404, id=id)
    for action in ("delete", "move", "restore"):
        jose.batch(action, link, photo)
    jose.call("PATCH", f"/groups/{group}", 404, json={"name": "volé"})
    jose.call("DELETE", f"/groups/{group}", 404)
    jose.call("PUT", "/groups/order", 204, json={"ids": [group]})
    assert jose.call("PATCH", f"/items/{mine}", json={"group_id": group})["group_id"] is None
    assert jose.titles(q="secret") == [] == jose.titles(group=group) == jose.titles(q="prive")
    seen = jose.changes()
    assert [i["id"] for i in seen["items"]] == [mine] and seen["groups"] == []
    assert jose.call("GET", "/groups") == {"groups": [], "all": 1, "inbox": 1, "trash": 0}
    jose.call("DELETE", "/trash", 204)
    assert [i["title"] for i in didine.items()] == [None, "secret"]
    # the same address can be in both libraries
    assert jose.link("https://example.org/secret")["outcome"] == "created"


def test_every_library_route_needs_a_token(client):
    paths = client.get("/api/openapi.json").json()["paths"]
    checked = 0
    for path, methods in paths.items():
        if path in ("/api/v1/server",):
            continue
        for method in methods:
            r = client.request(method, path.replace("{id}", str(uuid.uuid4())), json={})
            assert r.status_code == 401, (method, path, r.status_code)
            checked += 1
    assert checked > 15


# --- Synchronisation


def test_changes_since_the_last_time(didine):
    start = didine.changes()
    assert (start["items"], start["revision"], start["more"]) == ([], 0, False)
    epoch = start["epoch"]
    group = didine.group("Cuisine")
    item = didine.link(group_id=group)["item"]
    first = didine.changes(0, epoch)
    assert [i["id"] for i in first["items"]] == [item["id"]] and first["groups"][0]["name"] == "Cuisine"
    assert didine.changes(first["revision"], epoch)["items"] == []
    didine.call("DELETE", f"/groups/{group}", 204)
    second = didine.changes(first["revision"], epoch)
    assert second["items"][0]["group_id"] is None
    assert second["removed"] == [{"kind": "group", "id": group}]
    didine.batch("delete", item["id"])
    third = didine.changes(second["revision"], epoch)
    assert third["items"][0]["deleted_at"] is not None


def test_changes_come_in_several_parts(didine, monkeypatch):
    monkeypatch.setattr("savefordidine.library_api.CHANGES", 4)
    ids = {didine.link(f"https://example.org/{n}")["item"]["id"] for n in range(6)}
    didine.batch("delete", *ids)
    didine.group("Cuisine")
    since, epoch, seen, parts = 0, None, [], 0
    while True:
        part = didine.changes(since, epoch)
        seen += [i["id"] for i in part["items"]] + [g["name"] for g in part["groups"]]
        since, epoch, parts = part["revision"], part["epoch"], parts + 1
        if not part["more"]:
            break
    assert parts == 2 and set(seen) == ids | {"Cuisine"} and len(seen) == 7


def test_when_the_phone_must_start_again(didine):
    id = didine.link()["item"]["id"]
    epoch, since = didine.changes()["epoch"], didine.changes()["revision"]
    assert not didine.changes(since, epoch)["reset"]
    assert didine.changes(since, uuid.uuid4())["reset"], "another epoch"
    assert didine.changes(since)["reset"], "no epoch"
    assert didine.changes(since + 50, epoch)["reset"], "ahead of the server"
    didine.batch("delete", id)
    didine.call("DELETE", "/trash", 204)
    with session_factory().begin() as db:
        db.execute(update(Removal).values(removed_at=library.now() - timedelta(days=181)))
    worker.clean_trash()
    assert didine.changes(since, epoch)["reset"], "the removal is forgotten"
    assert not didine.changes(0, epoch)["reset"]


def test_one_epoch(client):
    with session_factory()() as db:
        assert db.scalar(select(func.count()).select_from(Library)) == 1


def test_changes_at_the_same_time_get_different_numbers(didine):
    from concurrent.futures import ThreadPoolExecutor

    with ThreadPoolExecutor(8) as pool:
        list(pool.map(lambda n: didine.link(f"https://example.org/{n % 10}"), range(40)))
    revisions = [i["revision"] for i in didine.items()]
    assert len(revisions) == 10 == len(set(revisions))
    with session_factory()() as db:
        assert db.scalar(select(User.revision).where(User.sub == "didine")) == max(revisions)
