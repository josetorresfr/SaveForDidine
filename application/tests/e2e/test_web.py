"""The website in a real browser, on a running stack: see conftest.py.

E2E_BROWSER=msedge uses the browser already installed on the computer.
"""

import io
import os
import re

import av
import httpx
import pytest
from axe_playwright_python.sync_playwright import Axe
from conftest import PUBLIC
from PIL import Image
from playwright.sync_api import Page, expect, sync_playwright

SIZES = {"pc": (1440, 900), "tablet": (768, 1024), "phone": (390, 800)}


def picture(size=(1200, 1600), colour="teal") -> dict:
    out = io.BytesIO()
    Image.new("RGB", size, colour).save(out, "JPEG")
    return {"name": "photo.jpg", "mimeType": "image/jpeg", "buffer": out.getvalue()}


def film(name="film.webm") -> dict:
    """Three seconds, in a format that every browser reads."""
    out = io.BytesIO()
    with av.open(out, "w", format="webm") as video:
        stream = video.add_stream("libvpx", rate=10)
        stream.codec_context.width, stream.codec_context.height = 320, 240
        stream.codec_context.pix_fmt = "yuv420p"
        frame = Image.new("RGB", (320, 240), "teal")
        for _ in range(30):
            for packet in stream.encode(av.VideoFrame.from_image(frame)):
                video.mux(packet)
        for packet in stream.encode():
            video.mux(packet)
    return {"name": name, "mimeType": "video/webm", "buffer": out.getvalue()}


@pytest.fixture(scope="module")
def chromium():
    with sync_playwright() as p:
        browser = p.chromium.launch(channel=os.environ.get("E2E_BROWSER"))
        yield browser
        browser.close()


@pytest.fixture
def page(chromium, person, request):
    """Signed in, in English, with no error in the console at the end."""
    width, height = SIZES[getattr(request, "param", "pc")]
    context = chromium.new_context(viewport={"width": width, "height": height}, locale="en-GB")
    page = context.new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if "Content Security Policy" in m.text else None)
    page.goto(f"{PUBLIC}/oauth2/start?rd=/")
    page.fill("#username", person.username)
    page.fill("#password", person.password)
    page.click("#kc-login")
    page.wait_for_url(f"{PUBLIC}/")
    yield page
    context.close()
    assert errors == []


def card(page: Page, name: str):
    return page.get_by_role("main").get_by_role("listitem").filter(has_text=name)


def add_link(page: Page, address: str, message: str = "Saved!") -> None:
    page.get_by_role("button", name="Add").first.click()
    page.get_by_label("Link address").fill(address)
    page.get_by_role("dialog").get_by_role("button", name="Add").click()
    expect(page.get_by_role("status").filter(has_text=message)).to_be_visible()


def add_images(page: Page, *files: dict) -> None:
    page.get_by_role("button", name="Add").first.click()
    page.get_by_label("Or images and videos").set_input_files(list(files))
    page.get_by_role("dialog").get_by_role("button", name="Add").click()
    expect(page.get_by_role("dialog")).to_have_count(0)


def rename(page: Page, old: str, title: str) -> None:
    page.get_by_role("button", name=re.compile(f"^Edit: .*{old}")).click()
    page.get_by_role("textbox", name="Title").fill(title)
    page.get_by_role("button", name="Save").click()
    expect(card(page, title)).to_be_visible()


def accessible(page: Page) -> None:
    page.wait_for_timeout(400)  # colours in transition would be measured halfway
    problems = Axe().run(page).response["violations"]
    assert [(p["id"], [n["html"][:200] for n in p["nodes"]]) for p in problems] == []


@pytest.mark.parametrize("page", SIZES, indirect=True)
def test_every_page_in_the_three_themes(page):
    expect(page.get_by_role("heading", name="Nothing to sort, everything to keep")).to_be_visible()
    accessible(page)
    add_link(page, "example.test/lemon-tart")
    add_images(page, picture(), picture((1600, 900), "pink"), film())
    page.get_by_role("link", name="Manage groups").click()
    page.get_by_label("New group").fill("Kitchen")
    page.get_by_role("button", name="Create").click()
    expect(page.get_by_role("link", name="Kitchen")).to_be_visible()
    for theme in ("Turquoise", "Garden", "Photo album"):
        page.goto(f"{PUBLIC}/account")
        page.get_by_label(theme).check()
        accessible(page)
        for path in ("/", "/?group=inbox", "/?q=nothing", "/trash", "/groups", "/download"):
            page.goto(PUBLIC + path)
            page.wait_for_load_state("networkidle")
            accessible(page)
            wide = page.evaluate("document.documentElement.scrollWidth - innerWidth")
            assert wide <= 0, (theme, path, "the page scrolls sideways")
    page.goto(PUBLIC)
    page.get_by_role("button", name=re.compile("^Edit: .*lemon")).click()
    accessible(page)
    page.keyboard.press("Escape")
    expect(page.get_by_role("dialog")).to_have_count(0)


def test_links(page):
    add_link(page, "https://example.test/lemon-tart?utm_source=x")
    tart = card(page, "example.test/lemon-tart")
    link = tart.get_by_role("link")
    assert link.get_attribute("target") == "_blank" and "noopener" in link.get_attribute("rel")
    add_link(page, "https://EXAMPLE.test/lemon-tart", "already in your library")
    expect(page.get_by_role("main").get_by_role("listitem")).to_have_count(1)
    page.get_by_role("button", name="Add").first.click()
    page.get_by_label("Link address").fill("javascript:alert(1)")
    page.get_by_role("dialog").get_by_role("button", name="Add").click()
    expect(page.get_by_role("alert")).to_have_text("This address is not a web link.")


def test_images(page):
    add_images(page, picture())
    item = page.get_by_role("main").get_by_role("listitem")
    expect(item).to_have_count(1)
    shown = item.locator("img")
    expect(shown).to_have_js_property("complete", True)
    assert shown.evaluate("i => i.naturalHeight") == 640
    item.get_by_role("button", name=re.compile("^Image from")).click()
    viewer = page.get_by_role("dialog")
    big = viewer.get_by_role("img")
    expect(big).to_have_js_property("naturalHeight", 1600)
    before = big.bounding_box()["height"]
    viewer.get_by_role("button", name="Zoom in").click()
    assert big.bounding_box()["height"] > before
    page.keyboard.press("Escape")
    expect(viewer).to_have_count(0)
    page.get_by_role("button", name="Add").first.click()
    page.get_by_label("Or images and videos").set_input_files(
        {"name": "page.jpg", "mimeType": "image/jpeg", "buffer": b"<html>"}
    )
    page.get_by_role("dialog").get_by_role("button", name="Add").click()
    expect(page.get_by_role("alert")).to_have_text("This file is not an accepted image.")


def test_videos(page):
    add_images(page, picture(), film())
    page.get_by_role("button", name="Videos", exact=True).click()
    item = page.get_by_role("main").get_by_role("listitem")
    expect(item).to_have_count(1)
    expect(item.locator("img")).to_have_js_property("naturalWidth", 320)
    item.get_by_role("button", name=re.compile("^Video from")).click()
    viewer = page.get_by_role("dialog")
    player = viewer.locator("video")
    player.evaluate("v => new Promise(done => { v.ontimeupdate = () => v.currentTime > 0.3 && done() })")
    accessible(page)
    # jumping ahead needs the server to send a part of the file
    player.evaluate("v => { v.pause(); v.currentTime = 2.5 }")
    expect(player).to_have_js_property("seeking", False)
    expect(player).to_have_js_property("currentTime", 2.5)
    with page.expect_download() as download:
        viewer.get_by_role("link", name="Download the video").click()
    assert download.value.suggested_filename.endswith(".webm")
    page.keyboard.press("Escape")
    expect(viewer).to_have_count(0)
    page.get_by_role("button", name="Add").first.click()
    page.get_by_label("Or images and videos").set_input_files(film() | {"buffer": b"<html>"})
    page.get_by_role("dialog").get_by_role("button", name="Add").click()
    expect(page.get_by_role("alert")).to_have_text("This file is not an accepted video.")


def test_a_video_the_browser_cannot_play(page):
    add_images(page, film())
    page.route("**/video", lambda route: route.fulfill(body=b"unknown", content_type="video/webm"))
    page.get_by_role("main").get_by_role("button", name=re.compile("^Video from")).click()
    expect(page.get_by_role("alert")).to_contain_text("This browser cannot play this video.")


def test_large_videos_and_their_limit(person):
    """Through nginx: more than an image can have, and the same answer from it as from the API."""
    browser, headers = person.browser(), {"Origin": PUBLIC}
    path = "/webapi/v1/items/00000000-0000-4000-8000-000000000001/video"
    # the limit is not reached: this is only refused for its content
    r = browser.put(path, content=b"x" * 90 * 1024 * 1024, headers=headers)
    assert (r.status_code, r.json()["code"]) == (415, "VIDEO_NOT_ACCEPTED")
    for size in (100 * 1024 * 1024 + 1, 110 * 1024 * 1024):
        r = browser.put(path, content=b"x" * size, headers=headers)
        assert (r.status_code, r.json()["code"]) == (413, "VIDEO_TOO_BIG")
    assert browser.put(path, content=b"x").status_code == 403, "not from our own pages"
    assert httpx.put(f"{PUBLIC}{path}", content=b"x", headers=headers).status_code == 401
    assert httpx.put(f"{PUBLIC}{path.replace('/webapi', '/api')}", content=b"x").status_code == 401


@pytest.mark.parametrize("megabytes", [21, 40])
def test_too_big_files_get_the_same_answer_everywhere(person, megabytes):
    path = "/webapi/v1/items/00000000-0000-4000-8000-000000000000/image"
    r = person.browser().put(path, content=b"x" * megabytes * 1024 * 1024, headers={"Origin": PUBLIC})
    assert (r.status_code, r.json()["code"]) == (413, "IMAGE_TOO_BIG")


@pytest.mark.parametrize("page", ["pc", "phone"], indirect=True)
def test_sorting(page):
    for n in ("a", "b", "c"):
        add_link(page, f"https://example.test/{n}")
        rename(page, f"test.{n}$", f"Title {n}")
    # two into a new group
    page.get_by_label("Select: Title a").check()
    card(page, "Title b").get_by_role("link").click()  # a click selects once something is selected
    expect(page.get_by_text("2 selected")).to_be_visible()
    page.get_by_role("button", name="Move").click()
    page.get_by_label("New group").fill("Kitchen")
    page.get_by_role("button", name="Create and move").click()
    expect(page.get_by_text("2 items moved to “Kitchen”")).to_be_visible()
    page.get_by_role("link", name=re.compile("^Kitchen")).click()
    expect(page.get_by_role("main").get_by_role("listitem")).to_have_count(2)
    page.get_by_role("link", name=re.compile("^Inbox")).click()
    expect(page.get_by_role("main").get_by_role("listitem")).to_have_count(1)
    # search, with the name of the group too, then Back
    page.get_by_role("searchbox").fill("kitchen TITLE")
    expect(page.get_by_role("heading", name="Results for")).to_be_visible()
    expect(page.get_by_role("main").get_by_role("listitem")).to_have_count(2)
    page.go_back()
    expect(page.get_by_role("heading", name="Inbox")).to_be_visible()
    # delete, undo, delete, restore
    for _ in range(2):
        page.get_by_label("Select: Title c").check()
        page.get_by_role("button", name="Delete").click()
        expect(page.get_by_text("All sorted")).to_be_visible()
        if _ == 0:
            page.get_by_role("button", name="Undo").click()
            expect(card(page, "Title c")).to_be_visible()
    page.get_by_role("link", name=re.compile("^Trash")).click()
    page.get_by_label("Select: Title c").check()
    page.get_by_role("button", name="Restore").click()
    expect(page.get_by_text("The Trash is empty.")).to_be_visible()


def test_groups(page):
    page.goto(f"{PUBLIC}/groups")
    for name in ("Kitchen", "Garden"):
        page.get_by_label("New group").fill(name)
        page.get_by_role("button", name="Create").click()
        expect(page.get_by_role("link", name=name)).to_be_visible()
    page.get_by_label("New group").fill("KITCHEN")
    page.get_by_role("button", name="Create").click()
    expect(page.get_by_role("alert")).to_have_text("A group already has this name.")
    page.get_by_role("button", name="Move Garden up").click()
    expect(page.get_by_role("main").get_by_role("listitem").first).to_contain_text("Garden")
    page.get_by_role("button", name="Rename Garden").click()
    page.get_by_label("Group name").fill("Flowers")
    page.get_by_role("button", name="Save").click()
    expect(page.get_by_role("link", name="Flowers")).to_be_visible()
    page.get_by_role("button", name="Delete the group “Flowers”").click()
    page.get_by_role("button", name="Delete the group", exact=True).click()
    expect(page.get_by_role("main").get_by_role("listitem")).to_have_count(1)


def test_emptying_the_trash(page):
    add_link(page, "https://example.test/old")
    page.get_by_label("Select: example.test/old").check()
    page.get_by_role("button", name="Delete").click()
    page.goto(f"{PUBLIC}/trash")
    page.get_by_role("button", name="Empty the Trash").click()
    page.get_by_role("button", name="Delete for ever").click()
    expect(page.get_by_text("The Trash is empty.")).to_be_visible()


def test_keyboard_only(page):
    add_link(page, "https://example.test/keyboard")
    page.reload()
    expect(card(page, "example.test/keyboard")).to_be_visible()
    for _ in range(40):
        page.keyboard.press("Tab")
        if page.evaluate("document.activeElement.ariaLabel") == "Edit: example.test/keyboard":
            break
    page.keyboard.press("Enter")
    expect(page.get_by_role("dialog")).to_be_visible()
    page.keyboard.press("Escape")
    expect(page.get_by_role("button", name="Edit: example.test/keyboard")).to_be_focused()


def test_download_page(page):
    page.goto(f"{PUBLIC}/account")
    page.get_by_role("link", name="Download the application").click()
    expect(page.get_by_role("heading", name="How to install it")).to_be_visible()
    expect(page.get_by_role("main")).to_contain_text(PUBLIC)  # the address to type in the application
    version = page.request.get(f"{PUBLIC}/webapi/v1/app/version")
    if version.status == 404:  # no release in this repository yet
        expect(page.get_by_text("No version is available yet")).to_be_visible()
        return
    button = page.get_by_role("link", name=re.compile(r"^Download \(.* MB\)$"))
    with page.expect_download() as download:
        button.click()
    assert download.value.suggested_filename == f"savefordidine-{version.json()['version_name']}.apk"


def test_the_application_is_not_offered_to_visitors():
    for path in ("/webapi/v1/app/apk", "/webapi/v1/app/version", "/api/v1/app/apk"):
        assert httpx.get(PUBLIC + path).status_code == 401
