# SaveForDidine: rollout progress

| | |
|---|---|
| Last updated | 2026-12-30 |
| Follows | [Rollout plan](rollout-plan.md) |
| Updated | Each time work from the plan is done, in the same pull request |

The plan says what each lot must deliver. This file says what is really done. "Done" means built and checked; anything not checked is said so.

## Summary

| Lot | State | Finished on | Main thing left |
|---|---|---|---|
| 0. Decisions and tools | In progress | | Signing key backup, application id |
| 1. Foundation and sign-in | In progress | | Trials A and B, sign-in from outside by both people |
| 2. Look and feel | Built | 2026-12-20 | `DESIGN.md` to be read and approved by José |
| 3. Library on the web | Built | 2026-12-20 | José's trial on test data, nightly backup on the server |
| 4. Saving from Android | Built | 2026-12-20 | Signed APK (José's key), and a trial on Didine's phone |
| 5. Full Android application | Built | 2026-12-20 | Smoothness with 10,000 items, on a real phone |
| 6. Previews and updates | Built | 2026-12-20 | The first signed release, and Didine installing an update herself |
| 7. MCP and OAuth | Built | 2026-12-20 | Connecting a real assistant to the deployed server |
| 8. Acceptance | Built | 2026-12-20 | The points only José and Didine can check: real phone, signed APK, an assistant on the server |

**Next:** the acceptance points left to José and Didine, listed under lot 8: a real phone and the first signed APK. Lots 2 to 8 are deployed on the server since 2026-12-21, with the search by AI assistants off. All lots are in `main`: the pull requests for [lots 0 and 1](https://github.com/josetorresfr/SaveForDidine/pull/1) and [lots 2 to 8](https://github.com/josetorresfr/SaveForDidine/pull/2) were merged on 2026-12-21.

## Lot 0: decisions and tools

| Work | State | Notes |
|---|---|---|
| Approve the specification and the design | Done | Both documents still say "To be reviewed" |
| Choose the application id | To do | Proposed: `com.savefordidine.app`. Needed before the first APK on Didine's phone |
| Confirm and back up the signing key | To do | José |
| Folder structure and `.gitignore` | Done | |
| GitHub Actions | Done | Secrets, server, website, Android and full stack. Runs on a pull request or a push to `main` |

**Finished when:**

- [x] a push runs the checks successfully
- [ ] the signing key can be read with `keytool` from its backup copy

## Lot 1: foundation and sign-in

| Work | State | Notes |
|---|---|---|
| Docker Compose stack | Done on the PC, without the worker | The worker comes with its first job, in lot 3 or 6 |
| Keycloak realm, set-up script, clients | Done, without the AI client | Website, Android and "My account" clients exist. The AI client comes in lot 7 |
| API: token checks, `/server`, `/me`, migrations | Done | |
| Empty website with sign-in, in two languages | Done | |
| "My account" page | Done | First name, last name, password. No rules on the choice of a password |
| Measure the memory | Done | About 0.9 GB at rest, of which 0.75 GB for Keycloak |
| Provision the server, point the domain name to it | Done | An existing server, shared with another application. The domain name and its HTTPS certificate work |
| Prepare the server | In progress | Docker, certificate and reverse proxy are ready. Left: waiting system updates and a restart, and SSH without passwords |
| First deployment, over HTTPS | Done | Behind the reverse proxy already there, so without the `caddy` container. The Keycloak accounts of the development PC were copied, once. No backup yet: test data only |
| Installation script for other people's servers | Run once on a real server, with two problems | `deploy/deploy.ps1`, which also sends the APK. Run on 2026-12-21 against the deployed server, over its installation, with `-ExistingProxy -Build`. Both images are on Docker Hub since 2026-12-21 (version 0.2.0 since 2026-12-30), so `-Build` is no longer needed; not yet installed from Docker Hub on a server. Both problems found there are fixed. The output fix ran on the real server; the Keycloak retry did not get a 401 to handle there yet: see the history |
| Trial A: Android share screen | In progress | Under 2 seconds on an emulator. To be confirmed on a real phone |
| Trial B: sign-in from a real phone | In progress | Sign-in works on an emulator with the deployed server. Left: a real phone, over several days |

**Finished when:**

- [ ] José and Didine can sign in from outside the home
- [x] tests refuse an expired token, a wrong audience and a forged identity header
- [x] the Keycloak administration console cannot be reached from the internet
- [ ] both trials have succeeded

### Trial A: where it stands

A minimal application is in `application/android/`. It receives a link or an image from the share menu, keeps it on the phone and closes at once; a short message confirms the save over the previous application. Its list shows how long each save took. It installs beside the future real application, under the id `com.savefordidine.app.trial`, and sends nothing to a server.

Measured on the Android 17 emulator on 2026-12-20, with a 5 MB image, 8 saves of each kind:

| Time from the share request | Median | Longest |
|---|---|---|
| Link, application not running | 1.2 s | 1.5 s |
| Link, application already running | 0.7 s | 0.9 s |
| Image, application not running | 1.1 s | 1.3 s |
| Image, application already running | 0.9 s | 1.0 s |

These are the times until the user is back in the previous application. The content itself is safe on the phone in less than 0.8 s. The first version, which showed its confirmation for about a second before closing, took 1.9 to 3.8 s, on a PC that was also more loaded.

**To finish it, on Didine's phone if possible:**

1. Install `application/android/app/build/outputs/apk/trial/app-trial.apk`.
2. Share a link from the browser and a photo from the gallery, five times each. Do it once more after restarting the phone.
3. With the phone connected to the PC, run `adb logcat -d -s Share` and read the "closed in" times. The trial succeeds if they are under 1,500 ms: the previous application is back about half a second after the time shown.

**Decided on 2026-12-20:** the user returns at once. Choosing a group while saving (SAVE-4) leaves version 1; items are sorted afterwards, in the library.

**Changed on 2026-12-22, at José's request:** when the library has groups, sharing first shows them, with the Inbox first, and saves after one tap. Without groups it still saves at once. With groups, the "closed in" times of the trial include the time spent choosing, so measure the trial in a library without groups.

Several images at once, HEIC conversion, duplicates and sending to the server were added in lot 4. The list no longer shows the times: they are in the Android log, under the tag `Share`.

### Trial B: where it stands

The trial application now has a sign-in part above its list. The user types the server address, then signs in on Keycloak's page in the browser. The tokens are encrypted with a key of the phone. At each opening, the application renews its access and asks the server who is signed in, then shows the dates of the sign-in and of the last successful check. Without a network it stays signed in; only a clear refusal from Keycloak asks for a new sign-in.

Checked on an emulator on 2026-12-20: José signed in to the deployed server with the trial application 0.2. With the development stack, an address without a server is refused.

**Still to check:**

- [x] still signed in after closing the application, and after more than 5 minutes (renewal): emulator, 2026-12-20
- [x] still signed in without a network: emulator, 2026-12-20
- [x] signing out: emulator, 2026-12-20
- [ ] a phone revoked in Keycloak must sign in again
- [ ] on a real phone: still signed in after a restart and several days

Since lot 4, signing in always asks for the password, even if the browser remembers the person.

## Lot 2: look and feel

| Work | State | Notes |
|---|---|---|
| Design skills | Read, not installed | Impeccable and Taste Skill hold written advice only. Their rules were followed; nothing was added to the Claude settings |
| Artistic directions | Done | Three proposed. José keeps all three: each person chooses on "My account" (ACC-7) |
| `DESIGN.md`, pictures in the sizes needed | Done | |
| Keycloak sign-in page, in two languages | Done | Always in Turquoise: nobody is known yet at that point |

**Finished when:**

- [ ] `DESIGN.md` is approved by José
- [x] text contrast meets WCAG 2.2 AA: a test computes it for the three themes

## Lot 3: library on the web

| Work | State | Notes |
|---|---|---|
| Items: API, list, filters, search, detail, editing | Done | |
| Opening links and images | Done | Images open on the whole screen, with zoom |
| Adding a link or images from the website | Done | Several images at once |
| Duplicates | Done | Found again, or brought back from the Trash |
| Groups | Done | |
| Deletion and Trash | Done | With "Undo" after a deletion |
| Worker | Done | Cleans the Trash after 30 days, and the files |
| Backup and restore scripts | Done | Not installed on the server yet, and no destination on another machine (T3) |

**Finished when:**

- [ ] José uses the website for real sorting on test data
- [x] one account can never see another account's items, as proven by tests
- [x] the library stays fluid with 10,000 generated items: answers in less than 50 ms, 60 images per second while scrolling, on the development PC
- [ ] a backup has been restored on another machine. Done in a second, separate installation on the same PC: accounts, links and images intact

## Lot 4: saving from Android

| Work | State | Notes |
|---|---|---|
| Sign-in with the server address | Done | |
| Saving links, images, several images, text containing a link | Done | HEIC photos become JPEG |
| Saving offline, sending later, once only | Done | Also what is shared before the first sign-in |
| Simple list, opening an item | Done | Shows what is waiting or refused |
| Signed APK in the repository | Done | Version 0.5 since 2026-12-21 (0.4 was the first release), signed with José's key and deployed: the server offers it, with the checksum of `version.json`. Not yet installed on a phone from the download page. The key's backup is still to do (lot 0) |

**Finished when**, on Didine's phone (checked on an emulator only, with the development server):

- [ ] a link and an image are each saved in under 2 seconds, with and without a network. On the emulator: closed after 0.1 to 0.4 s for a link, 0.4 to 1.3 s for images
- [ ] an item saved in airplane mode reaches the server once only, even after a phone restart. On the emulator: two images, sent after the restart without opening the application
- [ ] the items appear on the PC. On the emulator: they reach the server

With the application and its `trial` build on the same phone, Android asks which one to use at the end of the sign-in. Keep only one.

## Lot 5: full Android application

| Work | State | Notes |
|---|---|---|
| Synchronisation in both directions, and conflicts | Done | Changes waiting on the phone are sent first; the latest change wins |
| Groups, filters, search, editing | Done | Groups need a network, as the design says |
| Deletion and Trash | Done | With "Undo" |
| Sending an item to another application | Done | Also: saving an image in the phone's photos |
| French and English, change of language | Done | The language and the look follow the account, so they are the same on the website |
| Three themes | Done | Same colours as the website, checked by a test, and the same fonts |

**Finished when:**

- [x] the phone and the PC offer the same functions. Names and passwords are changed on the website only: the phone opens it
- [x] an update over the lot 4 version loses nothing: a test opens a lot 4 database holding an item not sent yet

With 10,000 items on the emulator: received in 25 s, once; a search answers at once. Scrolling is not smooth there, but the emulator has no graphics acceleration: Android's own Settings application is not smooth either (57 ms per image against 85 ms). To check on a real phone.

## Lot 6: previews and updates

| Work | State | Notes |
|---|---|---|
| Worker: title and preview image of links | Done | Three attempts. The worker has its own network to the internet, and the addresses fetched stay out of the logs. YouTube videos are read from YouTube's oEmbed service and image server, not from their page, which YouTube often replaces for a server with an "are you a bot" page. A page without a picture for sharing gets the site's own icon, drawn sharp in the middle of the thumbnail |
| Protection of the private network | Done | Every address of a name is checked, IPv4 and IPv6, including IPv4 hidden in IPv6. The connection goes to the address checked, and each redirect is checked again |
| Download page, after signing in | Done | Version, what is new, the SHA-256 and the steps to install, in French and English |
| Notice of a new version in the application | Done | Once each time the application starts; "Install" opens the download page |
| Publishing a release | Done | `build/build-apk.ps1`, which saves it in `deploy/apk` |

**Finished when:**

- [x] a preview never blocks a save: the save answers first, and the worker comes after
- [x] addresses on the private network are refused by tests: 31 kinds of address, redirects included
- [ ] Didine installs an update by herself from the website: needs the first signed release, made on José's PC with his key

Checked on the development server: a Wikipedia link saved from the phone got its title and photo, on the phone too. With a fake version 0.5 placed in the server's image for the test, the phone showed the notice, "Install" opened the download page, and the website downloaded the file under its version name. The fake version was removed afterwards: the repository has no APK until the first real release.

## Lot 7: MCP and OAuth

| Work | State | Notes |
|---|---|---|
| MCP endpoint with the official SDK, off by default | Done | mcp 2.4.0, at `/mcp`. While off, every MCP address is "not found" |
| OAuth sign-in through Keycloak, with a consent page | Done | Client `savefordidine-ai`, scope `mcp:search`. The consent text is in French and English |
| Read-only tool `search_items` | Done | Same results as the search box, Trash excluded. 30 searches a minute per person |
| Connection of a first AI assistant | Done in tests | The official MCP client goes through the whole chain against the real Keycloak. Connecting Claude needs the deployed server, with HTTPS |

**Finished when:**

- [x] the assistant finds only the items of the person who signed in: checked by the server tests and by the end-to-end test
- [x] its token is refused by the rest of the API, and the website's and phone's tokens are refused by the search

To turn it on in production and connect Claude: [deployment guide](../deploy/README.md#search-by-an-ai-assistant). The GitHub checks turn it on, so that its end-to-end checks run.

## Lot 8: acceptance

| Work | State | Notes |
|---|---|---|
| Design review and its major findings | Done | [Design review](design-review.md): 2 P1 and 1 P2 found and fixed, 3 P3 kept on purpose |
| Installation on a clean Ubuntu machine, following the documentation alone | Done, in a container | See below. It found a real gap, fixed |
| Restoring a backup on that machine | Done | Account, group, item and image file all came back; the image is identical |
| The 13 acceptance points | 9 met, 4 need José or Didine | Table below |
| Final README and installation guide | Done | The guide now says how to install Docker on a new server |

### The clean Ubuntu machine

Ubuntu 24.04 with nothing on it, in a privileged container on the PC, with Docker installed by Docker's own script as
the guide now says. The steps of `deploy.ps1` ran by hand inside it, with the same commands and the same file list, then
`backup.sh` and `restore.sh` exactly as the guide gives them.

**Found and fixed:**

- `deploy.ps1 -Build` did not send the `apk` folder, which the API image has needed since lot 6: the build failed on
  any new server. The script now sends it
- In `.env.example`, the value of `AI_REDIRECT_URIS` holds a space and was not quoted: reading `.env` from a shell
  failed. It is quoted now

**How it differs from a real server:** no SSH and no DNS name, so `deploy.ps1` itself did not run, only its commands;
the site was reached on its local port as a reverse proxy would, so Caddy and the HTTPS certificate were not part of
the test. Both were already checked on the real server in lot 1.

### The 13 acceptance points

From [section 10 of the specification](functional-specification.md#10-version-1-acceptance).

| # | Point | State | Proof, or what is left |
|---|---|---|---|
| 1 | Link and image saved through the share menu | Met on the emulator | Lot 4. Trial A on a real phone is still José's |
| 2 | Saved in airplane mode, sent once after reconnection | Met on the emulator | Lot 4, with a restart in the middle; unit tests for the queue |
| 3 | Saved over the mobile network, seen on the PC | **José** | Needs a real phone on the mobile network and the deployed server |
| 4 | Group created, filled, renamed, deleted, no item lost | Met | End-to-end tests; lot 5 on the emulator |
| 5 | Deleted on one side, gone on the other | Met | Lot 5 on the emulator, in both directions |
| 6 | Clean Ubuntu, documentation alone | Met, in a container | Above |
| 7 | A backup restored | Met | Above |
| 8 | Nothing without signing in, or from another account | Met | Server tests and end-to-end tests, the phone's, the website's and the assistant's tokens included |
| 9 | Every screen and message in French and English | Met | A test compares the two languages of the website; Android lint refuses a missing translation |
| 10 | The APK installs on Didine's phone, and a later one over it | **José and Didine** | Needs the APK signed with José's key |
| 11 | The APK in the repository, and no secret | **Half met** | No secret in the history or the tracked files. The signed APK is still to be published, by José with `build/build-apk.ps1` |
| 12 | Design review done, major findings fixed | Met | [Design review](design-review.md) |
| 13 | An AI assistant connects with OAuth and finds only its person's items | Met in tests | The official MCP client against the real Keycloak. Connecting Claude needs the deployed server |

**Finished when** the 13 points are met: version 1 is ready on the development side, and waits for points 3, 10 and
11, then the deployment.

## Last checks

Run on 2026-12-20, on the development PC, unless stated otherwise; the GitHub checks on `main` and the deployed server were checked again on 2026-12-21. The Android checks ran again after the lot 8 fix: 35 passed, no lint error.

| Check | Result |
|---|---|
| **All five GitHub checks**, first run | Passed, including the 32 end-to-end checks with none skipped |
| **All five GitHub checks**, on the pull request for lots 2 to 8 | Passed |
| **All five GitHub checks**, on `main` | Passed on every push since the merges, checked up to 2026-12-21. No warning since the move to the current GitHub actions |
| Server tests, style and format | 183 passed, on 2026-12-30 with the videos and the disk space |
| Website tests, style and types | 13 passed, on 2026-12-30 |
| Clean Ubuntu 24.04 in a container: installation, backup, restore | Passed, after the two fixes of lot 8 |
| Website in a real browser (three sizes, three themes, accessibility included) and end-to-end checks on the running stack | 33 passed, 15 skipped, with the search by AI assistants on; run again after the lot 8 fixes |
| End-to-end checks on the deployed server, from outside | 31 passed, 1 skipped (needs a short `COOKIE_REFRESH`), with lot 1 |
| Deployed server after the YouTube fix and the site icon fallback | Deployment check passed each time; the YouTube and microsoft.com links saved before were read again and got their picture |
| `deploy.ps1` on the deployed server, with `-ExistingProxy -Build` | Built and started; existing data and accounts kept. `keycloak-setup` failed with `HTTP 401`, passed when run alone; then health, home page and realm answer, the Keycloak console stays closed from outside. The end-to-end checks were not run. Not tried: Caddy, images from Docker Hub, a new server, an APK (none published yet) |
| Deployed server after lots 2 to 8, from outside | Website, sign-in, API and download page answer; the library needs signing in; the Keycloak console stays closed; the search by AI assistants is off. The end-to-end checks were not run there again |
| Android unit tests and lint | 39 passed, no lint error, on 2026-12-30 |
| Android on an emulator, with the development server | Lot 4: sign-in, link, duplicate, one and several images, HEIC, airplane mode with a restart, opening, signing out. Lot 5: changes in both directions, groups, search, selection, Trash, editing offline, three themes, two languages, image viewer, sending and saving an image. Optimised build included. Lot 6: link preview and new-version notice |
| Docker Hub release 0.1.0, by `build-server.ps1` | Website tests passed, both images built for amd64 and arm64 and published, public. `docker compose pull` in `deploy/` downloads them. Not run from Docker Hub on a server |
| Docker Hub release 0.2.0, by `build-server.ps1` | Website tests passed, both images published for amd64 and arm64, after all five GitHub checks passed on the commit. Not run from Docker Hub on a server |
| Phone sign-in on the emulator, with the deployed server | Works (José, by hand) |
| Secret scan | No leak in the history or the tracked files. The only finding is the PC's own `deploy/.env`, which git ignores |

The 15 checks skipped on the PC need other settings: 14 check that the administration console is not public, and cannot run while `DEV_ADMIN_URL` is set; 1 checks the renewal of the website session, and needs a short `COOKIE_REFRESH`. GitHub Actions runs all of them.

## History

| Date | What changed |
|---|---|
| 2026-12-20 | File created. Lots 0 and 1 in progress; the part of lot 1 that runs on the PC is built, and not committed yet |
| 2026-12-20 | Password rules removed from the specification, the design, the realm and the "My account" page. Applied to the Keycloak of the development PC; all checks run again |
| 2026-12-20 | Trial A started: minimal Android application, its tests and a GitHub Actions job. Compose stays at 2026.09.00, because later versions need a newer Android platform than the one installed |
| 2026-12-20 | Decision: return at once after a save, without a group choice. Specification 0.12, design 0.6 and plan 0.4 changed; trial application changed and measured again |
| 2026-12-20 | Server ready, checked from outside: it answers over HTTPS, without the application yet |
| 2026-12-20 | First deployment on the server, checked from outside, administration console included. The other application on the server still runs |
| 2026-12-20 | Public installation script from Windows over SSH, and release script for Docker Hub. Nothing is published yet |
| 2026-12-20 | Trial B started: sign-in written in the trial application, not fully tested |
| 2026-12-20 | Trial application 0.2: launcher icon made from the favicon picture, sign-in always visible above the list |
| 2026-12-20 | First sign-in from the Android application to the deployed server, on an emulator |
| 2026-12-20 | Pull request opened for lots 0 and 1. First run of the GitHub checks: all five passed |
| 2026-12-20 | Lot 2: three themes with a choice on "My account", `DESIGN.md`, sign-in page with Didine's portrait |
| 2026-12-20 | Lot 3: library on the website, worker, backup and restore. Search words are kept out of the server logs |
| 2026-12-20 | Lot 4: the Android application saves links and images, offline too, and sends them to the server |
| 2026-12-20 | Lot 5: the Android application offers the functions of the website, in both languages and the three themes |
| 2026-12-20 | Lot 6: link previews, the download page and the new-version notice |
| 2026-12-20 | Lot 7: search by an AI assistant through MCP, off by default |
| 2026-12-20 | Lot 8: design review, installation and restore on a clean Ubuntu, the 13 acceptance points. Two installation gaps found and fixed |
| 2026-12-21 | Lots 2 to 8 deployed on the server, databases backed up first. Website, sign-in and API checked from outside; the other application on the server still runs |
| 2026-12-21 | Both pull requests merged into `main`, after all five GitHub checks passed on each. Their branches deleted |
| 2026-12-21 | GitHub checks moved to the current versions of their actions, which run on Node.js 24: the deprecation warnings are gone |
| 2026-12-21 | Folders reorganised: source code in `application/`, maintainer scripts in `build/` (images to Docker Hub, signed APK), server kit in `deploy/` with the APK in `deploy/apk`, sent by `deploy.ps1` and mounted in the `api` container instead of being copied into its image. On the PC: website tests, Android unit tests, stack rebuilt and the APK read through the mount. `deploy.ps1` and the build scripts not run against a real server or Docker Hub |
| 2026-12-21 | Fix: a YouTube link saved on the server got the title " - YouTube" and no picture, because YouTube answered with its "are you a bot" page. YouTube videos now use its oEmbed service and image server. Deployed; the link already saved was read again |
| 2026-12-21 | A link whose page has no picture for sharing (microsoft.com) gets the site's icon: the largest one the page names, then `/apple-touch-icon.png` and `/favicon.ico`, three tries at most. Deployed; the microsoft.com link already saved was read again and got the logo on white |
| 2026-12-21 | `deploy.ps1` run for the first time against a real server: the deployed one, over its installation, with its own `.env` copied first so the secrets match. Two problems found, not fixed yet: with its output redirected (`*>&1`, a log file), Windows PowerShell 5.1 stops at the first line Docker writes to stderr; and `keycloak-setup` failed with `HTTP 401` after "website client aligned", as on the earlier deployment, and passed when run alone. Caddy, images from Docker Hub and the APK not tried |
| 2026-12-21 | Both `deploy.ps1` problems fixed. `deploy.ps1` no longer stops on the stderr of `ssh` and `scp`: their exit code alone decides; checked in Windows PowerShell 5.1 with the output redirected. `keycloak-setup` signs in again and repeats a call refused with `HTTP 401`, once: the likely cause is its 60-second token, used until it has expired on its own clock and arriving late on a loaded server (a token renewed after 75 s worked). Checked on the PC with a forced 401 and with a full run; not yet on the server |
| 2026-12-21 | First signed APK, version 0.4, built by `build-apk.ps1` with José's new key (tests, release, signature) and committed. Deployed by `deploy.ps1` with its output sent to a log file: it ran to the end, which checks the output fix on the real server. `keycloak-setup` passed without a 401 (Keycloak was not restarted this time), so the retry was not exercised there. The server reads the APK, its checksum matches `version.json`, and the download endpoints refuse anyone not signed in. Not checked: the download page while signed in, and installing on a phone |
| 2026-12-21 | The Android sign-in screen shows Didine's whole portrait, uncropped, instead of a small circle. The website has an About window (ⓘ in the top bar): version, "Made by José Torres", the whole garden picture, and the versions really running — the website's libraries from its lock file, and from the new `GET /about` the server's libraries, Python, PostgreSQL, Keycloak, oauth2-proxy and the Android version offered. Checked: 161 server tests, 13 website tests, Android unit tests (35) and lint, the sign-in screen on an emulator, and the About window in a browser on the local stack, signed in with a temporary account, desktop and phone sizes. Not deployed; end-to-end checks not run |
| 2026-12-21 | Version 0.5 of the Android application (the whole portrait on the sign-in screen) built, signed with the same key as 0.4, and committed. Deployed with the About window by `deploy.ps1`, its output in a log file. On the server: site healthy, `/about` and the APK routes refuse anyone not signed in, the API offers 0.5 with the checksum of `version.json` and reads its version, libraries and component images. Not checked there: the About window while signed in, and the update notice on a phone. New problem: the `ssh` that waits for `keycloak-setup` never returned, although the container had ended with 0 and nothing was left running on the server: the connection hung. It was stopped by hand, so `deploy.ps1` reported a Keycloak failure; its two last checks (APK and health) were done by hand. Not fixed: SSH keepalives (`ServerAliveInterval`) would end such a connection |
| 2026-12-21 | `deploy.ps1`: `ssh` and `scp` now send SSH keepalives (every 15 s, give up after a minute of silence from the server), so a hung connection fails instead of blocking the script. Checked against the server in Windows PowerShell 5.1 with the output redirected: a silent 75-second command is kept, and `scp` works with the same options. A hung connection itself was not reproduced |
| 2026-12-21 | First release on Docker Hub: version 0.1.0 of `josetorrescourriel/savefordidine-api` and `savefordidine-web`, also tagged `latest`, for amd64 and arm64, public, built by `build-server.ps1` from commit `8438cc1`, tagged `v0.1.0` on GitHub. `deploy.ps1` downloads them by default: the installation guides no longer ask for `-Build`. Checked: the website tests in the release script, both platforms on Docker Hub, and `docker compose pull` on the PC. The GitHub checks were not looked at, and no server has installed from Docker Hub yet |
| 2026-12-22 | SAVE-4 brought back into version 1, at José's request: sharing on Android lists the Inbox and the groups, and saves after one tap; without groups it saves at once; going back saves nothing. A link already saved moves to the chosen group. Specification 0.14, design 1.3 and plan 0.6 changed. Checked: Android unit tests (37, two new), and on the emulator, without a signed-in account and with two groups added to its local database for the test, then removed: saving at once without groups, saving into a chosen group, and going back. Not checked: on a real phone, with a signed-in account, and with images. Not released: the version is still 0.5 |
| 2026-12-22 | Android library: every card has a Move button beside Edit, so moving one item to a group no longer needs the long press that selects. It opens the same list as the selection, with the item's group marked and a field to create a group. Design 1.3 says so. Checked: unit tests (37), lint, and the build installed on the emulator. Not checked on screen: the library needs a signed-in account, which the emulator does not have |
| 2026-12-22 | Version 0.6 of the Android application (group choice when sharing, Move button on every card) built by `build-apk.ps1`, signed with the same key as 0.5, and deployed with the private kit, from the working folder: the code changes and the APK are not committed yet. Databases backed up first. On the server: site checked by the installation script, `version.json` offers 0.6, the APK in the `api` container matches its checksum, and the version endpoint refuses anyone not signed in. Not checked: the update notice and installing 0.6 on a phone. Two problems of the private `deploy.ps1` in Windows PowerShell 5.1, not fixed: with its output redirected, it still stops at the first line Docker writes to stderr (a first try ended during the build, with the site untouched); and started with `-File`, its `-Source` default is empty, so `-Source` must be given |
| 2026-12-30 | Videos can be saved, on the website and from the Android share menu, up to 100 MB: MP4, MOV, 3GP and WebM, kept unchanged, with a thumbnail and a player. The disk space used, in total and per person, is given by `python -m savefordidine.admin usage` and by an optional page for Cockpit (`deploy/cockpit`). Specification 0.15 and design 1.4 changed. Checked on the PC: 183 server tests, 13 website tests, Android unit tests (39) and lint, all the end-to-end checks on a separate stack (48 passed, 1 skipped, in Edge), and the Cockpit page in a container with Cockpit 337, signed in as root. Not checked: videos on a phone or an emulator, `backup.sh` and `restore.sh` with a video, and the message of the Cockpit page without administrative access. |
| 2026-12-30 | Videos and disk space deployed on the server with the private kit, from the working folder: nothing is committed yet. Databases backed up first; migration `0005` applied; the items, groups and accounts are all there; the other applications on the server still run. Page added to its Cockpit (version 360): its script answers there, the page itself was not opened. Version 0.7 of the Android application (videos) built by `build-apk.ps1`, signed with the same key as 0.6, and copied alone to the server, without restarting it: the API reads 0.7 with the right checksum, and refuses anyone not signed in. Not checked: the update notice, installing 0.7 and sharing a video on a phone, and saving a video on the deployed server while signed in |
| 2026-12-30 | The website's two buttons for the Android application, on "My account" and on the download page, show the Google Play logo. Server and website move to version 0.2.0, with the videos, the disk space and this logo. Checked on the PC: 183 server tests, 13 website tests, both buttons in a browser with made-up data in the turquoise theme; the end-to-end checks were not run again there. Deployed on the server with the private kit: site and API answer, `keycloak-setup` passed, the APK still matches its checksum, routes for signed-in people refuse the others, the Keycloak console stays closed, and the other applications still run. Not checked there: anything while signed in |
| 2026-12-30 | Version 0.2.0 of both images on Docker Hub, also tagged `latest`, for amd64 and arm64, built by `build-server.ps1` from commit `533d45b`, tagged `v0.2.0` on GitHub. All five GitHub checks passed on that commit first, end-to-end checks included; the Android one needed a second run, because Maven Central had refused a download (`429 Too Many Requests`). Checked: both platforms and both tags on Docker Hub. No server has installed from Docker Hub yet |
