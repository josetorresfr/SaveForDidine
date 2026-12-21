# Keycloak

Settings for [Keycloak](https://www.keycloak.org), which holds the accounts and the sign-in. The server uses the official Keycloak image: these files are not built into an image, `deploy/deploy.ps1` sends them to the server and `deploy/compose.yaml` mounts them.

| Path | Contents |
|---|---|
| `realm-savefordidine.json` | The `savefordidine` realm, imported at the very first start only: clients of the website and of the Android application, sign-up turned off |
| `setup.sh` | Run by the `keycloak-setup` container at each start, when `KEYCLOAK_ADMIN_PASSWORD` is set: aligns the realm with `deploy/.env` (secrets, addresses, sign-in theme), and creates or disables the client of AI assistants |
| `themes/savefordidine/` | The sign-in page, in French and English, with Didine's portrait |

Accounts are created in the administration console: see [Accounts](../../deploy/README.md#accounts).
