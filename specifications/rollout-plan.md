# SaveForDidine: development rollout plan

| | |
|---|---|
| Version | 0.5 |
| Date | 2026-12-20 |
| Based on | [Functional specification](functional-specification.md) 0.13, [technical design](technical-design.md) 0.7 |
| Progress | [Rollout progress](rollout-plan-progess.md) |

This plan says in which order version 1 is built, what each lot delivers, and how we know it is finished. It does not replace the specification or the design.

It gives no dates: they depend on José's availability. Each lot has a relative size instead (S, M, L).

## 1. Starting point

| Subject | State on 2026-12-20 |
|---|---|
| Functional specification | Approved |
| Technical design | Approved; five decisions open |
| Application code | None |
| Android tools | Android Studio, the SDK and build tools 36.0.0 are installed. The signing key and its backup are to be confirmed |
| Docker and Node.js | Installed on the development PC |
| Server | Not provisioned yet; it will be a new one. The domain name is chosen; it will be recorded in the private deployment repository, not here |
| Pictures | Available in `application/didine-pictures/` |

## 2. Principles

1. **Didine uses it early.** The shortest path leads to lot 4, when she can save from her phone. Everything not needed for that comes later.
2. **Test the riskiest parts first.** These are the Android share screen and sign-in through Keycloak from the phone. Both are tried in lot 1, before anything is built on them.
3. **Every lot ends with something usable**, deployed and tested, not with unfinished code.
4. **Deploy from lot 1.** An application that has run on the server since the beginning holds no surprise at the end.
5. **No real data without a backup.** Restoring is tested before Didine starts using the application.

## 3. Lots at a glance

```mermaid
flowchart LR
  L0["Lot 0<br/>Decisions, tools"] --> L1["Lot 1<br/>Foundation, sign-in"]
  L1 --> L3["Lot 3<br/>Library on the web"]
  L0 --> L2["Lot 2<br/>Look and feel"]
  L2 --> L3
  L3 --> L4["Lot 4<br/>Saving from Android"]
  L4 --> M{{"Didine starts"}}
  M --> L5["Lot 5<br/>Full Android"]
  M --> L6["Lot 6<br/>Previews, updates"]
  M --> L7["Lot 7<br/>MCP and OAuth"]
  L5 --> L8["Lot 8<br/>Acceptance"]
  L6 --> L8
  L7 --> L8
```

| Lot | Content | Size | Depends on |
|---|---|---|---|
| 0 | Decisions and tools | S | |
| 1 | Foundation and sign-in | L | 0 |
| 2 | Look and feel | S | 0 |
| 3 | Library on the web | M | 1, 2 |
| 4 | Saving from Android | L | 3 |
| 5 | Full Android application | L | 4 |
| 6 | Previews and updates | M | 4 |
| 7 | MCP and OAuth | M | 4 |
| 8 | Acceptance | M | 5, 6, 7 |

Lots 1 and 2 can run at the same time. So can lots 5, 6 and 7, as they mostly touch different folders.

## 4. Lots in detail

### Lot 0: decisions and tools

| Work | Who |
|---|---|
| Approve the specification and the design | José |
| Choose the application id (section 5) | José |
| Confirm the signing key; back up the key and its password | José |
| Create the folder structure, and complete `.gitignore` (`.env`, data, backups, build output) | Development |
| Set up GitHub Actions: tests, secret scan of files and history | Development |

**Finished when** a push runs the checks successfully, and the signing key can be read with `keytool` from its backup copy.

### Lot 1: foundation and sign-in

| Work | Requirements |
|---|---|
| Docker Compose stack: web, API, worker, PostgreSQL, Keycloak, oauth2-proxy | |
| Keycloak realm, its set-up script, the three clients and their audiences | ACC-1, ACC-3, ACC-4 |
| API: token checks, `/server`, `/me`, database migrations | ACC-1 |
| Empty website with sign-in, in French and English | ACC-1 |
| "My account" page: first name, last name, password | ACC-5 |
| Measure the memory used on the PC, then provision the server and point the domain name to it | |
| Prepare the server: firewall, Docker, automatic security updates | |
| First deployment on the server, over HTTPS | |
| **Trial A:** a minimal Android share screen that keeps a link and an image and returns in under 2 seconds | SAVE-1, SAVE-3 |
| **Trial B:** sign-in from a real phone, still valid after a restart and several days | ACC-2 |

Lot 1 starts on the PC without waiting for the server. Only the deployment, access from outside and trial B need it.

**Finished when:**

- José and Didine can sign in to the website from outside the home;
- tests refuse an expired token, a wrong audience and a forged identity header;
- the Keycloak administration console cannot be reached from the internet;
- both trials have succeeded. If one fails, the design is corrected before lot 3.

### Lot 2: look and feel

| Work |
|---|
| Install the recommended design skills, after checking what they contain |
| Propose two or three artistic directions, starting from Didine's pictures |
| **José and Didine choose one.** Decided on 2026-12-20: all three are kept, and each person chooses |
| Write `DESIGN.md`; prepare the icon, favicon and pictures in the sizes needed |
| Apply the look to the Keycloak sign-in page, in both languages |

**Finished when** `DESIGN.md` is approved and text contrast meets WCAG 2.2 AA.

### Lot 3: library on the web

| Work | Requirements |
|---|---|
| Items: API, list, filters, search, detail, editing | VIEW-1, VIEW-3 to VIEW-6 |
| Opening links and images | VIEW-2, VIEW-3 |
| Adding a link or an image from the website | SAVE-10 |
| Duplicates | SAVE-9 |
| Groups | GROUP-1 to GROUP-6 |
| Deletion and Trash | DEL-1 to DEL-3 |
| Backup script for both databases and the images | |

**Finished when:**

- José uses the website for real sorting on test data;
- one account can never see another account's items, as proven by tests;
- the library stays fluid with 10,000 generated items;
- **a backup has been restored successfully on another machine.**

### Lot 4: saving from Android

| Work | Requirements |
|---|---|
| Real sign-in, with the server address | ACC-2, APK-4 |
| Saving links, images, several images, and text containing a link | SAVE-1 to SAVE-3, SAVE-5, SAVE-7 |
| Saving offline and sending later, once only | SAVE-6 |
| Simple list, opening an item | VIEW-1 to VIEW-3 |
| First signed APK, placed in the repository and installed by hand | APK-3, APK-5 |

**Finished when**, on Didine's phone:

- a link and an image are each saved in under 2 seconds, with and without a network;
- an item saved in airplane mode reaches the server once only, even after a phone restart;
- the items appear on the PC.

**Milestone: Didine starts using it.** For two weeks, note every time she goes back to WhatsApp, and why. Those notes decide what is corrected first in the next lots.

### Lot 5: full Android application

| Work | Requirements |
|---|---|
| Synchronisation in both directions, and conflicts | SYNC-1 to SYNC-3 |
| Groups, filters, search, editing | VIEW-4 to VIEW-6, GROUP-1 to GROUP-6 |
| Deletion and Trash | DEL-1 to DEL-3 |
| Sending an item to another application | VIEW-7 |
| French and English, change of language | |

**Finished when** the phone and the PC offer the same functions, and an update over the lot 4 version loses nothing.

### Lot 6: previews and updates

| Work | Requirements |
|---|---|
| Worker: title and preview image of links, with protection of the private network | SAVE-8 |
| Download page with the APK and instructions, after signing in | APK-1, APK-2 |
| Notice of a new version in the application | APK-6 |

**Finished when** a preview never blocks a save, addresses on the private network are refused by tests, and Didine installs an update by herself from the website.

### Lot 7: MCP and OAuth

| Work | Requirements |
|---|---|
| MCP endpoint with the official SDK, off by default | AI-3 |
| OAuth sign-in through Keycloak, with a consent page | AI-1, AI-4 |
| Read-only tool `search_items` | AI-2 |
| Connection of a first AI assistant | AI-1 |

**Finished when** the assistant finds only the items of the person who signed in, and its token is refused by the rest of the API.

AI chat search itself needs its own specification, written after this lot.

### Lot 8: acceptance

| Work |
|---|
| Design review with the UI skills; correction of the major findings |
| Installation on a clean Ubuntu machine, following the documentation alone |
| Restoring a backup on that machine |
| Going through the 13 acceptance points of the specification |
| Final README and installation guide |

**Finished when** the 13 points are met. This is version 1.

## 5. Decisions and when they are needed

| Decision | Needed before | If it is late |
|---|---|---|
| Approval of the specification and the design | Lot 1 | Work may have to be redone |
| Server provisioned, domain name pointing to it | Deployment in lot 1 | Work continues on the PC, but trial B waits, then lot 4 |
| Artistic direction | Lot 3 | The screens would be done twice |
| Backup destination | End of lot 3 | Didine cannot start |
| Application id | First APK on Didine's phone, lot 4 | Cannot change afterwards without reinstalling |
| Mail server for forgotten passwords | Optional | José resets passwords |
| First AI assistant | Lot 7 | No effect on the other lots |

## 6. Deployment

### 6.1 Two repositories

| Repository | Content |
|---|---|
| **This one, public** | Application, Docker Compose files, example settings, installation guide. Nothing about José's real server |
| **José's deployment repository, private** | A `savefordidine/` folder for the real server: its settings, reverse-proxy route, firewall, operating notes |

The private folder follows the habits of that repository: a `README.md`, an `install.sh` that is safe to run again, an `.env.example`, ports open only on the server itself, and an entry in the server inventory. Real secrets stay on the server and are committed in neither repository.

### 6.2 Environments

| Environment | Where | Use |
|---|---|---|
| Development | José's PC, Docker | Daily work, with test data |
| Production | The server | From lot 1; real data from lot 4 |

A third environment would be too much for two users. Before each update, the production backup is restored on the PC and the migration is tried there.

### 6.3 Each release

1. The automated tests pass.
2. The migration has been tried on a copy of the production data.
3. Back up the server.
4. Update, then check: sign in, save a link from the phone, open it on the PC.
5. If something fails, return to the previous version and restore the backup.

## 7. Risks

| Risk | Effect | Response |
|---|---|---|
| Saving takes longer than with WhatsApp | Didine stops using it | Trial A in lot 1; measurement on her phone in lot 4 |
| The phone signs itself out | Items wait without being sent | Trial B over several days; clear notice in the application |
| Keycloak is too heavy for the server | Slowness, crashes | Measure memory on the PC at the start of lot 1, before ordering the server |
| Signing key lost | No more updates over the installed version | Verified backup in lot 0 |
| Secret published in the public repository | It must be considered compromised | Automatic scan from lot 0; secrets only on the server |
| Data lost | Loss of trust | Tested restore before lot 4 |
| New Google rules for applications outside the Play Store | Installation becomes harder | Free registration as a limited distribution developer, before the rules reach France |
| Very recent library versions do not work together | Time lost | Checked in lot 0; use the latest compatible version |
| Scope grows | Version 1 is delayed | New ideas go to section 9 |

## 8. Working rules

- One branch and one pull request per piece of work. `main` can always be deployed.
- Each requirement has at least one test, or a manual check noted in the pull request.
- Every text exists in French and English from the start.
- A decision that changes the design is written in the design in the same pull request.
- The APK is committed for real releases only.
- Each time work from this plan is done, the [progress file](rollout-plan-progess.md) is updated in the same pull request: state, gaps, results of the checks.

## 9. After version 1

In no particular order: AI chat search, other formats (PDF, video, notes), browser extension, choosing a group while saving (SAVE-4), sub-groups (GROUP-7), sharing between accounts.

## 10. Progress

The real state of each lot is in the [progress file](rollout-plan-progess.md).
