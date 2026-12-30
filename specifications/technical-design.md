# SaveForDidine: technical design

| | |
|---|---|
| Version | 1.4 |
| Date | 2026-12-30 |
| Status | To be reviewed; decisions to confirm in section 15 |
| Based on | [Functional specification](functional-specification.md) 0.15 |

This document says how version 1 is built. Identifiers such as SAVE-6 refer to the functional specification. Its assumptions marked [A] are treated as agreed.

Main changes since 0.1: Python server, Keycloak for all user management, PostgreSQL, an MCP endpoint for AI assistants, and no obfuscation.

## 1. Overview

```mermaid
flowchart LR
  phone["Android app<br/>local database + outbox"] --> tls
  pc["Browser on PC"] --> tls
  ai["AI assistant<br/>(MCP client)"] --> tls
  subgraph server["Ubuntu server, Docker Compose"]
    tls["HTTPS proxy<br/>Caddy or existing"] --> edge["web<br/>nginx + React site"]
    edge --> proxy["oauth2-proxy<br/>website sessions"]
    edge --> api["api<br/>FastAPI + MCP"]
    edge --> kc["keycloak<br/>accounts and sign-in"]
    worker["worker<br/>previews, clean-up"]
    api --> db[("PostgreSQL")]
    worker --> db
    kc --> db
    api --> files[("Images")]
    worker --> files
  end
  worker -->|link previews| sites["Public websites"]
```

Four ideas shape the design:

1. **The phone saves locally first.** Sharing never waits for the network, which makes it as quick as WhatsApp.
2. **The server holds the reference copy.** The phone keeps a synchronised copy; the website reads from the server.
3. **Keycloak says who the person is; the application says what belongs to them.** The application stores no password and has no account screen.
4. **One way to prove identity.** The website, the phone and AI assistants all reach the API with a token signed by Keycloak, so there is a single check to write and test.

## 2. Technology choices

Versions were read from the public registries on 2026-12-20. When the project is created, each takes its latest stable version, then is pinned by a lock file or an exact image tag.

| Part | Choice | Version |
|---|---|---|
| Website | React | 19.3.1 |
| | Tailwind CSS, with its Vite plugin | 4.3.5 |
| | Vite | 8.4.4 |
| | TypeScript | 7.1.2 |
| | TanStack Query, React Router, i18next, Lucide icons | Latest |
| Server | Python, FastAPI | FastAPI 0.168.3 |
| | SQLAlchemy, Alembic, psycopg | 2.1.10, 1.20.1, 3.3.10 |
| | Pillow for images | 13.0.0 |
| | PyAV for videos, which includes FFmpeg | 19.1.0 |
| AI access | Official MCP Python SDK (`mcp`) | 2.4.0 |
| Identity | Keycloak | 26.8.3 |
| | oauth2-proxy | 7.15.6 |
| Database | PostgreSQL | Latest major version supported by Keycloak |
| Android | Kotlin, Jetpack Compose, Room, WorkManager, Coil, AppAuth | Latest |

Why these choices:

- **Python and FastAPI** suit the official MCP SDK, which plugs into the same server, and follow an architecture José already operates.
- **PostgreSQL** is needed by Keycloak in any case. Using it for the application too means one database to run and back up. The two have separate databases and separate accounts.
- **Native Android** gives the best access to the share menu, background sending and offline storage.
- **TypeScript 7** is recent: if a tool such as the linter does not support it yet, the latest compatible version is used and the reason noted.

## 3. Repository

```text
SaveForDidine/
├── application/        the source code
│   ├── android/        Android project
│   ├── server/         API, MCP, worker, database migrations
│   ├── web/            React website and nginx configuration
│   ├── keycloak/       realm, set-up script, sign-in theme
│   ├── tests/          end-to-end checks, texts shared by the server and the phone
│   └── didine-pictures/  source illustrations
├── build/              maintainer's scripts: images to Docker Hub, signed APK to deploy/apk
├── deploy/             deploy.ps1, compose.yaml, Caddyfile, .env.example, backup and restore scripts
│   └── apk/            published APK and version.json
├── specifications/
└── DESIGN.md           colors, typography, spacing, motion
```

`.gitignore` already excludes signing keys. Before any code is written, it must also exclude `.env`, data, backups and build output.

### No obfuscation

The repository is public, so hiding the code would protect nothing and make faults harder to diagnose.

| Part | Rule |
|---|---|
| Server | The image contains the Python source as it is in the repository; no compilation step |
| Website | Ordinary Vite production build. Files are minified for speed, and source maps are published |
| Android | Unused code may be removed to reduce size, but names are kept (`-dontobfuscate`) |

## 4. Identity and user management

### 4.1 What Keycloak manages

| Subject | Where |
|---|---|
| Create, disable and delete accounts | Keycloak administration console |
| Temporary passwords and resets | Keycloak administration console |
| Protection against repeated failures | Realm settings |
| Two-factor authentication | Not offered for now (ACC-6); the "My account" page would need to ask for the code |
| Sessions and lost phones | Keycloak administration console |
| Change one's own first name, last name and password | "My account" page of the website; the API passes the change on to Keycloak |
| One's own sessions | Keycloak account page |
| Sign-in pages, in French and English | Keycloak, with a theme using `didine-portrait.webp` |

The realm is named `savefordidine`. Public registration is off. There is no password policy: any non-empty password is accepted (ACC-5). "Forgotten password" by e-mail stays off unless a mail server is configured; until then the administrator resets passwords.

The **administration console is never public**. It listens only on the server itself, and José reaches it through an SSH tunnel. The public address refuses the console and the `master` realm.

### 4.2 What the application keeps

The `users` table holds only the Keycloak identifier (`sub`), the preferred language and theme, and the library revision. The row is created at the first sign-in. The `sub` is used rather than the e-mail address, which can change.

Disabling an account blocks access and keeps the library. Deleting one in Keycloak does not delete the library; a documented server command does, after confirmation.

### 4.3 Clients

| Keycloak client | Used by | Method |
|---|---|---|
| `savefordidine-web` | oauth2-proxy | Authorization code, with a secret known to the server |
| `savefordidine-android` | Android application | Authorization code with PKCE, no secret |
| `savefordidine-account` | API, for the "My account" page | Service account, with a secret known to the server |
| `savefordidine-ai` | AI assistants | Authorization code with PKCE, no secret, listed return addresses only |

The API checks every token: signature, issuer, expiry, and **audience**. Tokens for the website and phone carry the audience `savefordidine-api`. Tokens for AI assistants carry the address of the MCP endpoint, so they cannot be used on the API, and the reverse.

### 4.4 Website sign-in

oauth2-proxy handles the sign-in and keeps the session in an encrypted `HttpOnly`, `Secure`, `SameSite=Lax` cookie. JavaScript never sees a token. Two entry points lead to the same API:

| Path | For | Identity |
|---|---|---|
| `/webapi/` | Website | nginx checks the cookie with oauth2-proxy, then adds the token. Changes coming from another site are refused |
| `/api/` | Phone | The token is sent by the application; cookies are ignored |

nginx removes any identity header sent from outside.

**My account.** Keycloak has no API for people to change their own password, so our API does it with the client `savefordidine-account`. Its only role is `manage-users`, the smallest built-in one that allows it. That role covers every ordinary account of the realm, so:

- the API only changes the account of the verified token, never one named in the request;
- Keycloak checks the current password first, so its protection against repeated failures applies;
- no rule is applied to the new password; passwords are never stored or logged by the API;
- the secret stays in `.env` on the server. Someone who took control of the API container could change accounts of the realm.

### 4.5 Phone sign-in

1. The user enters the server address. The application calls `GET /api/v1/server`, which confirms that it is a SaveForDidine server and returns the Keycloak address.
2. Sign-in opens in the system browser, so the application never sees the password.
3. The application receives a 5-minute access token and a long-lived offline token, encrypted with a key held by the Android Keystore and excluded from backups.

The realm must allow offline sessions to stay idle for 365 days. The default is shorter and would sign Didine out (ACC-2). Revoking the phone in Keycloak takes effect within 5 minutes.

If sign-in is refused, waiting items stay on the phone until the same person signs in again.

### 4.6 Realm set-up

The realm file is imported on the first start only. A script, safe to run again, then applies what must stay aligned: clients, audiences, return addresses, session durations and the absence of a password policy. Secrets come from `.env`, never from the realm file. The initial Keycloak administrator password is removed from `.env` after the first start.

## 5. AI search through MCP

### 5.1 Purpose and limit

A later specification will define searching the library by AI chat. Version 1 installs the foundation, so that this can be added without changing the architecture:

- the official SDK, served by the API at `/mcp` over streamable HTTP;
- OAuth sign-in through Keycloak;
- one read-only tool, `search_items`, with the same results as the search box (VIEW-5), to prove the whole chain.

The endpoint is **off by default** (`MCP_ENABLED=false`) and answers "not found" while off. No tool can add, change or delete anything.

### 5.2 OAuth

```mermaid
sequenceDiagram
  participant C as AI assistant
  participant M as MCP endpoint
  participant K as Keycloak
  participant D as Didine
  C->>M: First request, no token
  M-->>C: 401, with the address of the metadata
  C->>M: Read the metadata
  M-->>C: Keycloak is the sign-in server
  C->>K: Authorization request with PKCE
  K->>D: Sign in and consent
  K-->>C: Token for this MCP endpoint only
  C->>M: search_items, with the token
  M-->>C: Items from Didine's own library
```

| Topic | Design |
|---|---|
| Role | The MCP endpoint only verifies tokens. Keycloak signs people in and issues tokens |
| Scope | `mcp:search`, an optional Keycloak scope that adds the MCP address as audience. The client may also ask for `offline_access`, as the MCP SDK does when Keycloak offers it, so that Didine does not sign in again each day |
| Audience check | Done by the SDK, with `validate_token_resource=True` set explicitly, as it is not yet the default |
| Assistants | Pre-registered public client `savefordidine-ai`, with PKCE and consent. Its return addresses are in `AI_REDIRECT_URIS`; it is disabled while the search is off |
| Discovery | nginx serves the authorization server metadata at the addresses of RFC 8414 and OpenID Connect, taken from Keycloak; other `/.well-known/` addresses are "not found" |
| Automatic registration | Off. If an assistant requires it, it is opened only for named hosts |
| Experimental Keycloak features | Not used. Client ID metadata documents and resource indicators are still marked experimental in its documentation |
| Host and origin | Limited to the public domain, against DNS rebinding |
| Rate | 30 searches a minute per person |
| Sessions | Stateless: each request carries its token, and a restart of the API loses nothing |

The SDK's session manager must be started by FastAPI's own start-up code, because the start-up code of a mounted application does not run.

### 5.3 Privacy

When Didine uses an assistant, the results it requests leave the server and reach that assistant's provider. The consent page says so, in French and English. The tool returns titles, addresses, notes, group names and dates, never image files. Titles, notes and addresses come from outside websites, so the tool presents them as data, not as instructions.

## 6. Data model

| Table | Main columns |
|---|---|
| `users` | id, Keycloak `sub` (unique), language, theme, library revision, last forgotten removal |
| `groups` | id, user, name, normalised name, search text, position, revision |
| `items` | id, user, type, group (nullable), title, note, search text, created, changed, deleted (nullable), revision |
| `item_urls` | item, user, original address, hash of the normalised address; preview state, attempts and next attempt (lot 6) |
| `item_images` | item, MIME type, size, width, height. The files carry the id of the item |
| `item_videos` | item, MIME type, size, width, height, duration. Same folder and same file names as the images |
| `removals` | user, kind, id, revision, removed at |
| `library` | library epoch |

There is no job queue: the worker finds its work in the rows themselves, so nothing can be lost between the two.

Rules:

- **No group means Inbox.** The Inbox is not a real group.
- **One group at most** (GROUP-3) follows from the single `group` column.
- **Group names** are unique per user on the normalised name, which ignores case and surrounding spaces (GROUP-5).
- **Deleting a group** clears the group of its items in the same transaction (GROUP-4).
- **Deleting an item** fills `deleted`. Permanent removal deletes the row and records the id in `removals`. The worker then deletes the files that no longer belong to an item.
- **New item types** get their own detail table; existing rows do not change. A phone that does not know a type shows a generic card inviting the user to update.
- **Search** finds items that contain every word typed, or part of it, in the title, address, note or group name. Each item keeps these texts without accents or capitals in one column, with a trigram index. The phone applies the same rule to its own copy.
- **Revisions** are assigned while the user's row is locked, so changes become visible in the same order as their numbers and no phone can miss one.

## 7. Saving

### 7.1 From the phone

```mermaid
sequenceDiagram
  participant O as Other app
  participant S as Share screen
  participant L as Phone storage
  participant W as Background worker
  participant A as Server
  O->>S: Share link or images
  S->>S: Choose a group, if there are any
  S->>L: Copy content, create item with its id
  S-->>O: Confirmation, then return
  W->>A: Send when a network is available
  A-->>W: Accepted, or already known
  W->>L: Mark as sent
```

1. A light, transparent screen receives the share (`text/plain`, `image/*`, `video/*`, one or several).
2. Images are copied to private storage **before the screen closes**, because Android's permission to read them can end with it.
3. If the local copy of the library has groups, the screen lists the Inbox, then the groups, and waits for one tap (SAVE-4). Without groups it goes on at once. Going back saves nothing, and a toast says so. The list comes from the phone, so it works offline too.
4. The item is written to the local database with a UUID created on the phone, in the chosen group. It is now saved. A link already in the library moves to the chosen group; an image is sent first and its group just after, as for any change.
5. The screen closes at once, and a toast confirms the save over the previous application. A card is drawn only if saving takes more than half a second, or to explain an error for about four seconds.
6. WorkManager sends the item as soon as there is a network, and retries with increasing delays, including after a restart.

**Sent once only:** the server treats the UUID as the key. If the phone resends an item because a reply was lost, the server returns the existing one.

**Links inside text** (SAVE-7): the first `http` or `https` address becomes the item, and the remaining text becomes the note. Text without an address is refused with a clear message, since text notes are outside version 1.

**Not signed in:** the content is kept, and sent after sign-in. It goes to the first person who signs in.

**Refused by the server:** the item stays in the list of the phone, marked as refused, and does not hold back the others.

### 7.2 Duplicates

Addresses are compared in a normalised form: lower-case host, no default port, and no known tracking parameters (`utm_*`, `fbclid`, `gclid`). The original address is what opens.

- The phone and the server apply the same rules; `application/tests/shared/texts.json` holds examples that both must pass.
- The phone checks its local copy, so it can usually report a duplicate at once, even offline.
- The server has the final word through a unique index on user and normalised address. The phone then adopts the existing item.
- If the existing item is in the Trash, it is restored and moved to the top.

Images are not compared.

### 7.3 Images

| Topic | Rule |
|---|---|
| Accepted | JPEG, PNG, WebP, GIF, AVIF, checked by content rather than file name |
| HEIC | Converted to JPEG on the phone before sending, as most PC browsers cannot show it. Reduced above 40 million pixels |
| Refused | SVG and anything else, or more than 20 MB |
| Original | Kept unchanged, so it may contain the photo's location; visible only to its owner |
| Thumbnail | WebP, created by the server without metadata, with a limit on pixel count |

### 7.4 Videos

| Topic | Rule |
|---|---|
| Accepted | MP4, MOV and 3GP (served as `video/mp4`) and WebM, checked by content rather than file name |
| Refused | Anything else, more than 100 MB, or a picture beyond 8K. The size leaves time for a slow phone: Android stops a background job after 10 minutes, and links wait behind the files |
| Original | Kept and played unchanged. There is no conversion, which would load the server, so some browsers cannot play some videos, HEVC ones above all: a message then offers the download |
| Playing | The server answers requests for a part of the file (`Range`), so a video starts before it is complete and can be moved through |
| Thumbnail | One picture taken about one second in, made like the thumbnail of an image |

### 7.5 Link previews

The worker reads the page's title and preview image after the item is saved. It makes three attempts, one minute then half an hour apart, then gives up, and the item shows its address. An address it refuses is not tried again. Some sites block this kind of access, so missing previews are normal.

A title typed by the person is kept. A preview is the server's own work: phones receive it, but it does not win over a change made earlier on a phone and not sent yet.

Since users choose the address, the worker is restricted:

- only `http` and `https`, on ports 80 and 443;
- every resolved address is checked, and private, local, link-local and Docker addresses are refused, in IPv4 and IPv6;
- the connection uses the address that was checked, so a second DNS answer cannot redirect it;
- each redirect is checked again, five at most;
- limits of 10 seconds, 2 MB for the page and 5 MB for the image;
- the image is re-encoded, never served as received;
- the worker is the only container that reaches the internet, through a network of its own that no other container shares;
- the addresses fetched stay out of the logs.

## 8. Synchronisation

Each user's library has a revision number, increased by every change. The phone remembers the last one it received and asks for what came after.

1. The phone sends its waiting changes (the outbox).
2. It calls `GET /changes?since=<revision>` and receives changed items, changed groups and removed ids.
3. It applies them and stores the new revision in one local transaction.

This happens when the application opens, when the user pulls to refresh, and after a background send. The website reloads its data when opened or focused.

| Case | Behavior |
|---|---|
| Item edited, moved or deleted offline | Queued in the outbox, like a save |
| Groups created, renamed, reordered or deleted | Needs a network in version 1 |
| Same item changed in two places | The latest change wins for the whole item. The phone sends its own clock with each request so that the server can correct a wrong one; less than 10 seconds is ignored |
| Item moved offline to a group deleted since | Goes to the Inbox |
| Phone not synchronised for 180 days | Full download, as older removal records are cleaned up; the outbox is kept |
| Server restored from a backup | The restore changes the library epoch, which triggers a full download. The phone keeps showing its copy meanwhile, and removes at the end what the server no longer has |

Images already viewed stay in a persistent cache on the phone, limited to 1 GB, the one viewed longest ago removed first, never one waiting to be sent (SYNC-2).

The phone also reads `GET /me` at each synchronisation, for the theme and the language chosen on the website.

## 9. API

Routes start with `/api/v1` for the phone and `/webapi/v1` for the website, and use JSON, except image uploads. Errors return a stable code that each client translates. FastAPI publishes the API description, from which the website's TypeScript client is generated.

| Route | Purpose |
|---|---|
| `GET /server` | Public. Confirms a SaveForDidine server and gives the Keycloak address |
| `GET /me`, `PATCH /me` | Signed-in person, preferred language and theme |
| `GET /items` | List, filter and search, by page |
| `PUT /items/{id}` | Save a link; safe to repeat. The answer says whether it is new, already there or back from the Trash |
| `PUT /items/{id}/image` | Save an image: the body of the request is the file itself; safe to repeat |
| `PUT /items/{id}/video` | Save a video, in the same way |
| `GET /items/{id}`, `PATCH /items/{id}` | Read one; change title, note or group, delete or restore |
| `POST /items/batch` | Move, delete or restore several items |
| `GET /items/{id}/image`, `/video`, `/thumbnail` | Files, for their owner only |
| `DELETE /trash` | Empty the Trash |
| `GET /groups`, `POST /groups`, `PATCH` and `DELETE /groups/{id}` | Groups, with item counts |
| `PUT /groups/order` | Reorder groups |
| `GET /changes` | Synchronisation, 500 changes at a time |
| `GET /app/version`, `GET /app/apk` | Current version and APK download, after signing in |
| `GET /about` | For the website's About window, after signing in: the server's version (`pyproject.toml`), its libraries as installed, the Android version offered, and the versions of Python, PostgreSQL (asked to the database), Keycloak and oauth2-proxy (their images in `compose.yaml`) |

Signing in, signing out and passwords are handled by Keycloak and oauth2-proxy, so they are not in this list.

Every library query is restricted to the signed-in user. Another user's item returns "not found", so its existence is not revealed. Being a Keycloak administrator gives no access to libraries in the application.

## 10. Security

Identity is covered in section 4, AI access in section 5 and link previews in section 7.5.

| Topic | Design |
|---|---|
| Transport | HTTPS only; the released APK refuses plain HTTP |
| Lost phone | Revoking it blocks further access. It cannot erase what is already on the phone, which relies on its screen lock |
| Website headers | Strict content security policy, no embedding in other sites, no content-type guessing |
| Containers | No root privileges or added capabilities; only the HTTPS proxy is exposed to the internet |
| Networks | PostgreSQL is reachable only by the containers that need it, and has no published port |
| Secrets | In `.env` only; start-up fails with a clear message if one is missing |
| Logs | No passwords, tokens, saved addresses or notes |

## 11. Android application

| Topic | Choice |
|---|---|
| Minimum version | Android 10 (API 29) |
| Application id | `com.savefordidine.app` (section 15) |
| Permissions | Internet, network state and what WorkManager needs; the share menu needs no photo or storage permission |
| Local data | One database per account, so waiting items never reach the wrong account |
| Languages | Android resources in French (default) and English; choice in the application, kept on the server with the account |
| Look | The three themes of `DESIGN.md`, chosen on the website or in the application; their fonts are in the application |
| Backups | None: neither to Google's servers nor to a new phone, which receives everything from the server |
| Icon | Adaptive icon made from `didine-favicon.webp`, with the face inside the safe area |

Signing out while items are waiting shows a warning first. They stay on the phone until the same person signs in again; otherwise the local copy is deleted.

**Browsing and search** (VIEW-1, VIEW-3 to VIEW-6) work on the local copy, so they are immediate and available offline, except for images never viewed before.

**Opening links** (VIEW-2) uses the standard Android view action. **Sending an item** to another application (VIEW-7) uses the standard share menu, without SaveForDidine in it; images are copied for it to a temporary folder that only the chosen application may read. **Downloading** an image puts a copy in a "SaveForDidine" album of the phone, without asking for a permission.

**Moving** (GROUP-2): every card has a Move button beside Edit, which lists the Inbox and the groups with the item's own marked, and can create a group and move into it; one item needs no long press. Several items are moved after a long press selects them, with the same list.

### 11.1 Release

The APK is built and signed on José's PC, so the signing key never leaves it. The key and its password stay outside the repository.

1. Increase the version code and version name.
2. Run the tests, then build the signed release.
3. Check the signature with `apksigner` and compare the certificate with the previous release.
4. Run `build/publish_apk.py`, which copies the result to `deploy/apk/savefordidine.apk` and writes `deploy/apk/version.json` (version, SHA-256, notes in French and English). It refuses a version that is not higher than the previous one.
5. Commit, push, and redeploy the server.

`build/build-apk.ps1` runs steps 2 to 4. The APK is not in an image: `deploy.ps1` sends `deploy/apk` to the server and Compose mounts it, read-only, in the `api` container, so the website and the repository always offer the same file. The server offers it only if its SHA-256 matches `version.json`. The application compares its version with `GET /app/version` once each time it starts and, if a newer one exists, shows a notice whose button opens the website's download page.

Git keeps every APK ever committed. Only real releases are committed, and the file must stay well under GitHub's limit of 100 MB per file.

## 12. Website

- A single-page React application, built by Vite and served by nginx on the same domain as the API.
- Organised by feature: library, groups, trash, download. Shared components use only the colors and sizes from `DESIGN.md`.
- Long lists load by page and draw only visible items, to stay fluid with 10,000.
- Multiple selection works with mouse and keyboard.
- The download page shows the version and the installation steps in both languages (APK-2).
- The library and download pages also work on a phone, where Didine downloads the APK.
- Translations are in two files, French and English; a test fails if a key is missing from either.

The website works for existing sessions only if Keycloak runs. Items saved on the phone meanwhile are kept and sent later.

## 13. Deployment and backup

### 13.1 Containers

| Container | Role |
|---|---|
| `web` | nginx: website, entry points, protection of the Keycloak console |
| `api` | FastAPI and MCP |
| `worker` | Same image as `api`: link previews and daily clean-up |
| `oauth2-proxy` | Website sessions |
| `keycloak` | Accounts and sign-in |
| `postgres` | Databases of the application and of Keycloak |
| `caddy` | HTTPS certificates; optional |

Keycloak makes this heavier than a minimal server. Measured on the PC in lot 1: about 1 GB in use at rest, of which 0.8 GB for Keycloak. 4 GB of memory leaves room for image processing and for building on the server.

`web` listens only on the server itself. HTTPS comes either from the `caddy` container, enabled by a Compose profile, or from a reverse proxy already on the server.

The settings of the real server (route, firewall, operating notes) are kept in José's private deployment repository, never in this public one. Behind a shared Caddy, the `web` container joins Caddy's Docker network and publishes no public port.

### 13.2 Installation

Requirements: Ubuntu with Docker and Compose, a domain name pointing to the server, ports 80 and 443 open, and SSH keys set up between the Windows PC and the server.

1. Clone the repository on the PC.
2. Run `deploy/deploy.ps1` with the domain name. Over SSH, it sends the Compose files, the APK and the Keycloak settings, creates `.env` with random secrets on the server, downloads the images and starts them. `-Build` builds the images on the server instead.
3. Open the Keycloak console through an SSH tunnel and create the accounts.

The `web` and `api` images are published on Docker Hub by `build/build-server.ps1`, run by José. `compose.yaml` names their exact version.

Database migrations run at start-up, after an automatic copy of the database.

### 13.3 Backup

- A nightly script, `backup.sh`, dumps both databases, then copies the images and videos, and keeps the last 14. These files never change: each is stored once for all the backups. Permanent removals are paused while it runs.
- The Keycloak database is essential: without it, accounts get new identifiers and no longer match their libraries.
- Backups must also be copied **to another machine**: a backup on the same disk does not protect against losing that disk. `.env` is kept separately, in a password manager.
- The restore script, `restore.sh`, checks everything before touching anything, puts both databases, the images and the videos back, and changes the library epoch.
- Anything saved after the last backup is lost in a restore.

### 13.4 Scheduled jobs

| Job | Frequency |
|---|---|
| Permanent removal of items deleted 30 days ago | Daily |
| Cleaning of old removal records | Daily |
| Deletion of files without an item | Every 10 minutes |
| Link previews | Continuous |

## 14. Tests and build order

### 14.1 Tests

| Level | Covers |
|---|---|
| Server | Rules, API, separation between accounts, repeated sends, preview restrictions, on a real PostgreSQL |
| Identity | With a real Keycloak: wrong audience, expired token, disabled account, forged identity headers, console not public |
| MCP | With the official client: sign-in, search, refusal of API tokens, "not found" when off |
| Android | Share handling, outbox, synchronisation conflicts, database migrations |
| Website | Main scenarios with Playwright, at 1440, 768 and 390 pixels; accessibility with axe |
| Real phone | Share menu, airplane mode, installing one version over another |
| Deployment | Installation on a clean Ubuntu machine, backup and restore |

GitHub Actions runs the automated tests and a secret scan on each push. It has no access to the signing key.

| Acceptance point | Checked by |
|---|---|
| 1, 2, 10 | Real phone |
| 3, 5 | Real phone with the deployed server |
| 4, 8, 9 | Automated tests |
| 6, 7 | Deployment test |
| 11 | Secret scan of files and history, release checklist |
| 12 | Design review |
| 13 | MCP and identity tests |

### 14.2 Build order

The build order, with what each lot delivers and when it is finished, is in the [rollout plan](rollout-plan.md).

## 15. Decisions to confirm

| # | Decision | Proposed | Why it matters |
|---|---|---|---|
| T1 | Application id | `com.savefordidine.app` | Cannot change after the first installation without reinstalling. It avoids a personal name, as the APK is public |
| T2 | Size and host of the new server | Ubuntu LTS, 4 GB of memory, with a public address | About 1 GB is used at rest. Being new, it has no reverse proxy, so the `caddy` container is used |
| T3 | Backup destination | Not known | Needed before real use |
| T4 | Mail server for forgotten passwords | None | Without one, the administrator resets passwords |
| T5 | First AI assistant to support | Claude | Decides the return addresses to register |

## 16. Requirement coverage

| Requirements | Section |
|---|---|
| SAVE-1 to SAVE-7 | 7.1 |
| SAVE-8 | 7.5 |
| SAVE-9 | 7.2 |
| SAVE-10 | 7.3, 9, 12 |
| VIEW-1, VIEW-3 to VIEW-6 | 6, 9, 11, 12 |
| VIEW-2, VIEW-7 | 11 |
| GROUP-1 to GROUP-6 | 6, 8, 9 |
| GROUP-7 | Not in version 1 (priority "Could") |
| DEL-1 to DEL-3 | 6, 9, 13.4 |
| ACC-1 to ACC-5 | 4 |
| ACC-7 | 6, 9, `DESIGN.md` |
| SYNC-1 to SYNC-3 | 8 |
| APK-1 to APK-6 | 3, 9, 11.1, 12 |
| AI-1 to AI-4 | 5 |

## 17. References

- [Keycloak as an MCP authorization server](https://www.keycloak.org/securing-apps/mcp-authz-server)
- [MCP Python SDK: authorization](https://py.sdk.modelcontextprotocol.io/run/authorization/)
- [MCP Python SDK: adding to an existing application](https://py.sdk.modelcontextprotocol.io/run/asgi/)
