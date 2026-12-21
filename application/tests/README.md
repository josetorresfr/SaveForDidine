# Tests

| Path | Contents |
|---|---|
| `e2e/` | End-to-end checks of a running stack, with Playwright: sign-in, website, protections, search by an AI assistant. They create their own accounts with the administrator of `deploy/.env`, and delete them at the end |
| `shared/texts.json` | Examples of texts that the server and the Android application must both handle in the same way; the tests of each side read it |

The unit tests are beside their code, in `server/tests`, `web/src` and `android/app/src/test`.

## End-to-end checks

On a development stack started from [`deploy/`](../../deploy/README.md#on-a-development-pc), from the root of the repository:

```bash
pip install -r application/tests/e2e/requirements.txt
playwright install chromium
pytest application/tests/e2e
```
