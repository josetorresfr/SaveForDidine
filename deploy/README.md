# Installing SaveForDidine

Everything a server needs. The short version, for a server that downloads the images from Docker Hub, is in the
[README at the root](../README.md#installing-your-own-server-with-the-images-of-docker-hub); this guide has the details.

Needs Docker with Compose, and Python 3 for the settings script.

| File | Contents |
|---|---|
| [`deploy.ps1`](deploy.ps1) | Installs or updates a server of your choice, from a Windows PC, over SSH |
| [`compose.yaml`](compose.yaml) | The containers, and the version of the images to download from Docker Hub |
| [`init_env.py`](init_env.py), [`.env.example`](.env.example) | Create `.env`, with random secrets; `.env` itself is never committed |
| [`Caddyfile`](Caddyfile) | HTTPS certificate and reverse proxy, unless the server already has one |
| [`postgres/init.sh`](postgres/init.sh) | Creates the two databases at the very first start |
| [`backup.sh`](backup.sh), [`restore.sh`](restore.sh) | Backup and restore, run on the server |
| [`cockpit/`](cockpit) | A page for Cockpit with the disk space used, optional |
| [`apk/`](apk/README.md) | The Android application that the server offers for download |

The server also needs [`application/keycloak`](../application/keycloak/README.md), which `deploy.ps1` sends with this folder.

## On a development PC

```bash
cd deploy
python init_env.py
docker compose up -d --build
```

| Address | What |
|---|---|
| http://localhost:8095 | Website |
| http://127.0.0.1:8195/auth/admin | Keycloak administration console |

To open the console on the website's port instead, at http://localhost:8095/auth/admin, add this line to `.env` and run
`docker compose up -d --build` again. Never do this on a server: it would make the console public.

```
DEV_ADMIN_URL=http://localhost:8095/auth
```

## On a server

The script runs on a Windows PC and works on the server over SSH.

### What you need

- An Ubuntu server with Docker, Compose and Python 3, and ports 80 and 443 open
- A domain name pointing to the server
- **SSH keys set up on both sides, before the first deployment:** the private key on the Windows PC, its public key on
  the Ubuntu server. The script never asks for a password
- On the server, `root` or an account of the `docker` group

On a new Ubuntu server, Docker's own script installs Docker and Compose; Python 3 is already there:

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker ubuntu    # then sign in again, so that the group applies
```

### SSH keys

In PowerShell, on the PC:

1. Create the two keys, unless `%USERPROFILE%\.ssh\id_ed25519` already exists. Do not overwrite an existing key.

   ```powershell
   ssh-keygen -t ed25519
   ```

2. Add the **public** key to the server. This asks for the password of the server account, one last time.

   ```powershell
   Get-Content $env:USERPROFILE\.ssh\id_ed25519.pub | ssh ubuntu@savefordidine.example.org "umask 077; mkdir -p .ssh; tr -d '\r' >> .ssh/authorized_keys"
   ```

3. Check: this must answer `ok` without asking for a password.

   ```powershell
   ssh -o BatchMode=yes ubuntu@savefordidine.example.org "echo ok"
   ```

The file without `.pub` is the private key: it stays on the PC, and is never copied to the server, sent or committed.
If it has a passphrase, load it first with `ssh-add`; the Windows service "OpenSSH Authentication Agent" must be running.

### Install or update

```powershell
cd deploy
.\deploy.ps1 savefordidine.example.org -SshUser ubuntu
```

| Option | Use |
|---|---|
| `-SshUser` | Account on the server; `root` by default |
| `-SshHost` | Address for SSH, when it is not the domain name |
| `-ExistingProxy` | The server already has a reverse proxy. Send the domain name to `127.0.0.1:8095`, passing `Host` and `X-Forwarded-Proto` |
| `-Build` | Build the images on the server instead of downloading them |

The files go to `~/savefordidine` on the server: this folder, with the APK of `apk/`, and `application/keycloak`. Its secrets are created there by the first installation, and stay there.
Without `-ExistingProxy`, Caddy obtains the HTTPS certificate. The same command updates the server: it first copies the
databases to `~/savefordidine/backups`. These copies hold personal data and are never deleted automatically.

If Windows refuses to run the script, start it with
`powershell -ExecutionPolicy Bypass -File .\deploy.ps1 savefordidine.example.org`.

## The Android application

`deploy.ps1` sends [`apk/`](apk/README.md) to the server at each run; the `api` container reads it there. Signed-in
people install the application from the website's **Download** page, on their phone, and the application tells them
when a newer one exists. To offer a new version: [`build/build-apk.ps1`](../build/README.md#android-application-to-deployapk),
commit, then run `deploy.ps1` again. Until the first release, the download page says that no version is available.

## Accounts

The administration console listens on the server only. From another computer, open an SSH tunnel first, then use the
same address as on a development PC:

```bash
ssh -L 8195:127.0.0.1:8195 user@server
```

1. Sign in with `KEYCLOAK_ADMIN` and `KEYCLOAK_ADMIN_PASSWORD`, from `deploy/.env` (on a server, `~/savefordidine/deploy/.env`).
2. In the `master` realm, create your own administrator with the `admin` role. Sign in with it, then delete the
   temporary one.
3. Empty `KEYCLOAK_ADMIN_PASSWORD` in `.env` and run `docker compose up -d`.
4. In the `savefordidine` realm, create one user per person, with a temporary password.

## Search by an AI assistant

Off by default: `/mcp` then answers "not found". An assistant connected to it can only search, and only in the library of the person who signed in; that person sees a consent page which says that the results are sent to the assistant's provider. [Technical design](../specifications/technical-design.md), section 5.

To turn it on:

1. In `.env`, set `MCP_ENABLED=true`. `AI_REDIRECT_URIS` lists where assistants come back after the consent, separated by spaces; it already has Claude's.
2. Keycloak is changed by the setup step, which needs an administrator: put your own administrator's name and password in `KEYCLOAK_ADMIN` and `KEYCLOAK_ADMIN_PASSWORD`.
3. Run `docker compose up -d`. The log of `keycloak-setup` ends with `AI assistants: on`.
4. Empty `KEYCLOAK_ADMIN_PASSWORD` again.

To connect Claude, add a custom connector with the address `https://<your address>/mcp`, and in its advanced settings the OAuth client ID `savefordidine-ai`, without a secret. Another assistant needs its return address in `AI_REDIRECT_URIS`, then the same steps.

To turn it off, set `MCP_ENABLED=false` and follow steps 2 to 4: the assistants' client is disabled. Access that was already given lasts until its session ends; to end it at once, sign out the person in the administration console (Users, then Sessions).

## Backup

On the server, `backup.sh` copies both databases, the images and the videos while everything keeps running, and keeps the last 14
backups in `~/savefordidine/backups`. Try it once, then let `crontab -e` run it every night:

```bash
bash ~/savefordidine/deploy/backup.sh
```

```
15 3 * * * bash $HOME/savefordidine/deploy/backup.sh >> $HOME/savefordidine/backup.log 2>&1
```

**A backup on the same disk does not protect against losing that disk.** Put another machine in `BACKUP_COPY_TO`, in
`.env`, for example `backup@nas.example.org:savefordidine`: each backup is then sent there with rsync, which needs an SSH
key without a passphrase. `.env` itself is not in the backups: keep it in a password manager.

To put a backup back, on the same server or on a new one with the same `.env`:

```bash
bash ~/savefordidine/deploy/restore.sh ~/savefordidine/backups/2026-12-20_031500
```

It first checks that the backup is complete, then asks before replacing everything. The phones download the library
again by themselves. Restore one on a test machine from time to time: it is the only proof that backups work.

## Disk space

The space used in total, and by each person:

```bash
docker compose exec api python -m savefordidine.admin usage
```

If the server has [Cockpit](https://cockpit-project.org), the same figures can have their own page there, with the
databases, the backups and the free space:

```bash
sudo bash ~/savefordidine/deploy/cockpit/install.sh
```

Sign in to Cockpit again: the page is under **Tools**, **SaveForDidine**, and needs administrative access. If the backups
are not in `~/savefordidine/backups`, add their folder to the command. Run it again after an update.

Both show sizes and numbers of items, never what was saved. A deleted account whose library remains appears under its
Keycloak `ID`.

## Deleting an account for good

Delete the person in the Keycloak console, then their library on the server. Note their Keycloak `ID` first.

```bash
docker compose exec api python -m savefordidine.admin libraries
docker compose exec api python -m savefordidine.admin delete-library <ID>
```

## Good to know

- `docker compose down` keeps the data. **`docker compose down -v` deletes all of it.**
- `.env` holds every secret. Keep a copy in a password manager, never in Git.
- If `PUBLIC_URL`, `WEB_CLIENT_SECRET` or `ACCOUNT_CLIENT_SECRET` changes, the administrator password must be set in `.env` for that start.
- A `.env` created before the "My account" page has no `ACCOUNT_CLIENT_SECRET`: add one, with a value from
  `python3 -c "import secrets; print(secrets.token_hex(24))"`.

## End-to-end checks

On a running development stack. They create their own accounts and delete them.

```bash
pip install -r application/tests/e2e/requirements.txt
playwright install chromium
pytest application/tests/e2e
```

## Publishing a version

For the maintainer: building the images and publishing them on Docker Hub, and building the signed APK into `apk/`,
are explained in [`build/README.md`](../build/README.md).
