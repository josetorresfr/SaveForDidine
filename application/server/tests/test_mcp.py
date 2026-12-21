"""Search by an AI assistant, with the official MCP client, on the real application served by uvicorn."""

import socket
import threading
import time

import anyio
import httpx
import httpx2
import pytest
import uvicorn
from conftest import ISSUER, bearer, token
from mcp import Client
from mcp.client.streamable_http import streamable_http_client
from test_library import Person

from savefordidine.main import create_app
from savefordidine.mcp_search import CALLS_PER_MINUTE
from savefordidine.settings import get_settings


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


@pytest.fixture
def mcp_url(client, monkeypatch):
    """The whole application, with the search on, as it runs behind nginx."""
    port = free_port()
    public = f"http://127.0.0.1:{port}"
    monkeypatch.setattr(get_settings(), "mcp_enabled", True)
    monkeypatch.setattr(get_settings(), "public_url", public)
    server = uvicorn.Server(uvicorn.Config(create_app(), port=port, log_level="warning", lifespan="on"))
    thread = threading.Thread(target=server.run, daemon=True)
    thread.start()
    while not server.started:
        time.sleep(0.05)
    yield public + "/mcp"
    server.should_exit = True
    thread.join(5)


def ai_token(url: str, sub="didine", **changes) -> str:
    return token(sub=sub, aud=url, scope="openid mcp:search", azp="savefordidine-ai", **changes)


def search(url: str, access: str, **arguments):
    async def run():
        http = httpx2.AsyncClient(headers=bearer(access))
        async with Client(streamable_http_client(url, http_client=http)) as assistant:
            tools = (await assistant.list_tools()).tools
            return tools, await assistant.call_tool("search_items", arguments)

    return anyio.run(run)


def test_off_by_default(client):
    for path in ("/mcp", "/.well-known/oauth-protected-resource/mcp"):
        assert client.post(path, json={}).status_code == 404
        assert client.get(path).status_code == 404


def test_an_assistant_is_sent_to_keycloak(mcp_url):
    r = httpx.post(mcp_url, json={"jsonrpc": "2.0", "id": 1, "method": "ping"})
    assert r.status_code == 401
    metadata_url = r.headers["www-authenticate"].split('resource_metadata="')[1].split('"')[0]
    metadata = httpx.get(metadata_url).json()
    assert metadata["resource"] == mcp_url
    assert metadata["authorization_servers"] == [ISSUER]
    assert metadata["scopes_supported"] == ["mcp:search"]


def test_search_finds_only_the_persons_own_items(client, mcp_url):
    didine, jose = Person(client, "didine"), Person(client, "jose")
    kitchen = didine.group("Cuisine")
    didine.link("https://example.org/tarte-aux-pommes", title="Tarte aux pommes", group_id=kitchen)
    didine.link("https://example.org/soupe", title="Soupe", note="pour l'hiver")
    old = didine.link("https://example.org/tarte-ancienne", title="Vieille tarte")["item"]
    didine.call("PATCH", f"/items/{old['id']}", json={"deleted": True})
    jose.link("https://example.org/tarte-de-jose", title="Tarte de José")

    tools, result = search(mcp_url, ai_token(mcp_url), words="TARTE")
    assert [t.name for t in tools] == ["search_items"]
    assert tools[0].annotations.read_only_hint is True
    found = result.structured_content["items"]
    assert [(i["title"], i["group"]) for i in found] == [("Tarte aux pommes", "Cuisine")]
    # the group's name and the note are searched too, like in the search box
    assert len(search(mcp_url, ai_token(mcp_url), words="cuisine")[1].structured_content["items"]) == 1
    assert (
        search(mcp_url, ai_token(mcp_url), words="hiver")[1].structured_content["items"][0]["title"]
        == "Soupe"
    )
    # José sees only his own
    result = search(mcp_url, ai_token(mcp_url, sub="jose"), words="tarte")[1]
    assert [i["title"] for i in result.structured_content["items"]] == ["Tarte de José"]
    # someone who never used the application has an empty library
    assert search(mcp_url, ai_token(mcp_url, sub="nobody"))[1].structured_content["items"] == []


def test_a_limit_and_more(client, mcp_url):
    didine = Person(client, "didine")
    for n in range(3):
        didine.link(f"https://example.org/{n}")
    result = search(mcp_url, ai_token(mcp_url), limit=2)[1].structured_content
    assert (len(result["items"]), result["more"]) == (2, True)


def post(url: str, access: str | None, **headers) -> httpx.Response:
    message = {"jsonrpc": "2.0", "id": 1, "method": "ping"}
    if access:
        headers |= bearer(access)
    return httpx.post(url, json=message, headers={"Accept": "application/json, text/event-stream"} | headers)


def test_each_token_only_where_it_belongs(client, mcp_url):
    # the token of the website or the phone is refused by the search
    assert post(mcp_url, token()).status_code == 401
    # the assistant's token is refused by the rest of the API
    assert client.get("/api/v1/items", headers=bearer(ai_token(mcp_url))).status_code == 401
    # a token for another MCP server, an old one, or one from someone else
    assert post(mcp_url, ai_token("https://other.example/mcp")).status_code == 401
    assert post(mcp_url, ai_token(mcp_url, exp=int(time.time()) - 600)).status_code == 401
    assert post(mcp_url, ai_token(mcp_url, iss="https://evil.example/realms/x")).status_code == 401
    # without the scope that Didine agreed to
    assert post(mcp_url, token(aud=mcp_url, scope="openid")).status_code == 403
    assert post(mcp_url, ai_token(mcp_url)).status_code == 200


def test_only_our_own_address(mcp_url):
    """Against DNS rebinding: a page elsewhere cannot use the browser of someone signed in."""
    assert post(mcp_url, ai_token(mcp_url), Host="evil.example").status_code in (403, 421)
    assert post(mcp_url, ai_token(mcp_url), Origin="https://evil.example").status_code == 403


def test_rate_limit(client, mcp_url):
    async def run():
        http = httpx2.AsyncClient(headers=bearer(ai_token(mcp_url)))
        async with Client(streamable_http_client(mcp_url, http_client=http)) as assistant:
            results = [await assistant.call_tool("search_items", {}) for _ in range(CALLS_PER_MINUTE + 1)]
        other = httpx2.AsyncClient(headers=bearer(ai_token(mcp_url, sub="jose")))
        async with Client(streamable_http_client(mcp_url, http_client=other)) as assistant:
            return results, await assistant.call_tool("search_items", {})

    results, jose = anyio.run(run)
    assert [r.is_error for r in results].count(True) == 1 and results[-1].is_error
    assert "too many" in results[-1].content[0].text
    assert not jose.is_error  # each person has their own limit
