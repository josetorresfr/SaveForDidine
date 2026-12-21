"""Search by an AI assistant, through the whole chain: the official MCP client finds the sign-in server,
Didine signs in and consents in Keycloak, then the assistant searches her library.

Runs only when the stack has MCP_ENABLED=true and AI_REDIRECT_URIS includes REDIRECT (the GitHub checks do).
"""

import html
import re
import uuid

import anyio
import httpx
import httpx2
import pytest
from conftest import PUBLIC, new_browser
from mcp import Client
from mcp.client.oauth import BrowserAuth, RegisteredClient, ServerSettings
from mcp.client.streamable_http import streamable_http_client

MCP = f"{PUBLIC}/mcp"
ISSUER = f"{PUBLIC}/auth/realms/savefordidine"
#: where the test's own listener receives the code; registered only on test stacks
REDIRECT = "http://127.0.0.1:8977/callback"
own = {"Origin": PUBLIC}

pytestmark = pytest.mark.skipif(
    httpx.get(f"{PUBLIC}/.well-known/oauth-protected-resource/mcp").status_code != 200,
    reason="needs MCP_ENABLED=true",
)


def form(page: httpx.Response) -> tuple[str, dict[str, str]]:
    action = html.unescape(re.search(r'<form[^>]*action="([^"]+)"', page.text)[1])
    hidden = dict(re.findall(r'<input[^>]*type="hidden"[^>]*name="([^"]+)"[^>]*value="([^"]*)"', page.text))
    return action, hidden


def browser(person, seen: dict, answer: str = "accept"):
    """Stands for Didine's browser: signs in, reads the consent page, then accepts or declines."""

    def visit(url: str) -> None:
        with new_browser() as b:
            page = b.get(url)
            action, fields = form(page)
            page = b.post(action, data=fields | {"username": person.username, "password": person.password})
            seen["consent"] = page.text
            action, fields = form(page)
            b.post(action, data=fields | {answer: "yes"})  # then back to the assistant's listener

    async def open_url(url: str) -> None:
        await anyio.to_thread.run_sync(visit, url)

    return open_url


def assistant(person, seen: dict, answer: str = "accept") -> BrowserAuth:
    return BrowserAuth(
        "SaveForDidine tests",
        server_settings={
            MCP: ServerSettings(
                client=RegisteredClient(issuer=ISSUER, client_id="savefordidine-ai"),
                redirect_uri=REDIRECT,
                allow_fixed_redirect_uri=True,  # the address registered in Keycloak for the tests
            )
        },
        open_url=browser(person, seen, answer),
    )


async def search(auth: BrowserAuth, words: str) -> list[str]:
    async with (
        httpx2.AsyncClient(auth=auth) as http,
        Client(streamable_http_client(MCP, http_client=http)) as ai,
    ):
        result = await ai.call_tool("search_items", {"words": words})
    return [i["title"] for i in result.structured_content["items"]]


def test_an_assistant_searches_after_consent(admin, person):
    other = type(person)(admin, "Other")
    try:
        for who, title in ((person, "Tarte aux pommes"), (other, "Tarte de quelqu'un d'autre")):
            b = who.browser()
            body = {"url": "https://example.test/t", "title": title}
            r = b.put(f"/webapi/v1/items/{uuid.uuid4()}", json=body, headers=own)
            assert r.status_code == 200, r.text
        seen: dict = {}
        auth = assistant(person, seen)
        assert anyio.run(search, auth, "tarte") == ["Tarte aux pommes"]
        # the consent page names the assistant and says where the results go (AI-4)
        consent = html.unescape(seen["consent"])
        assert "AI assistant" in consent or "Assistant IA" in consent
        said = ("sent to the company that provides this assistant", "envoyés à l'entreprise qui fournit")
        assert any(text in consent for text in said)

        # the token the assistant received opens nothing else
        tokens = anyio.run(auth.for_server(MCP).get_tokens)
        api = httpx.get(f"{PUBLIC}/api/v1/items", headers={"Authorization": f"Bearer {tokens.access_token}"})
        assert api.status_code == 401
        # and the phone's token does not open the search
        phone = {"Authorization": f"Bearer {person.phone()['access_token']}"}
        ping = {"jsonrpc": "2.0", "id": 1, "method": "ping"}
        assert httpx.post(MCP, json=ping, headers=phone).status_code == 401
    finally:
        admin.call("DELETE", f"/users/{other.id}")


def test_declining_gives_no_access(person):
    seen: dict = {}
    with pytest.raises(Exception):  # noqa: B017 (the SDK reports it in its own words)
        anyio.run(search, assistant(person, seen, answer="cancel"), "tarte")
    assert "consent" in seen
