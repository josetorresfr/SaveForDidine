# Application

The source code of SaveForDidine. Nothing here is needed to install a server from Docker Hub: that is [`deploy/`](../deploy/README.md).

| Folder | Contents | Becomes |
|---|---|---|
| [`server/`](server/README.md) | Python API (FastAPI), search by an AI assistant (MCP), background worker, database migrations | The `savefordidine-api` image |
| [`web/`](web/README.md) | React website, and the nginx settings that serve it and protect the other entry points | The `savefordidine-web` image |
| [`android/`](android/README.md) | Android application, Kotlin and Jetpack Compose | The APK, in `deploy/apk` |
| [`keycloak/`](keycloak/README.md) | Keycloak settings: the realm, its set-up script, the sign-in page theme | Sent to the server by `deploy/deploy.ps1`, read by the official Keycloak image |
| [`tests/`](tests/README.md) | End-to-end checks of a running stack, and examples shared by the server and the phone | Run by the GitHub checks |
| [`didine-pictures/`](didine-pictures/README.md) | Didine's illustrations, and the script that makes the sizes the website and the sign-in page need | Pictures inside the website, the sign-in page and the application icon |

How they fit together: [technical design](../specifications/technical-design.md). Their look: [`DESIGN.md`](../DESIGN.md).

## Building

- Both images: [`build/build-server.ps1`](../build/README.md), or `docker compose up -d --build` in `deploy/` on a development PC
- The signed APK: [`build/build-apk.ps1`](../build/README.md)

The Dockerfiles in `server/` and `web/` expect the **root of the repository** as their build context.
