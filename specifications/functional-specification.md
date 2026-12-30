# SaveForDidine: functional specification

| | |
|---|---|
| Version | 0.15, draft |
| Date | 2026-12-30 |
| Status | To be reviewed; open questions in section 11 |
| Source | [`initial_prompt.md`](../initial_prompt.md) |

Anything marked **[A]** is an assumption added in this draft. It is not in the original request and needs confirming.

## 1. Context and goal

Didine browses the web on her phone and wants to keep what she finds. Today she does it by sharing links and images to José's WhatsApp account. That works for sending but not for keeping: favorites are mixed with conversation, unsorted, and hard to find again.

SaveForDidine replaces that habit. It must:

1. make saving from the phone as quick as sharing to WhatsApp;
2. make anything saved in it easy to find, open, sort and delete;
3. give access to the same content from a PC.

Point 1 decides whether the application succeeds. If saving takes longer than WhatsApp does, the old habit will return.

## 2. Users

| User | Needs |
|---|---|
| **Didine**, main user | Save in a few seconds from any application, then find and sort her favorites on phone or PC |
| **José**, administrator | Install and maintain the server, manage accounts |

Each person has their own account and their own library, which other users cannot see in the application. Sharing a library or a group between accounts is out of scope for version 1.

## 3. Scope

| Included in version 1 | Not included in version 1 |
|---|---|
| Android application | iPhone application |
| Website for PC | Browser extension |
| Server on Ubuntu, deployed with Docker | Publishing on the Play Store |
| URLs, images and videos | PDF, text notes and other formats |
| Groups, deletion, search [A] | Sharing between users, public links |
| User management in Keycloak | Account screens in the application |
| Secure access point for AI assistants, with one search tool | AI chat search itself, to be specified later |
| | Import of the favorites already sent to WhatsApp |

## 4. Vocabulary

| Term | Meaning |
|---|---|
| **Item** | One saved thing: a URL, an image or a video |
| **Group** | A named collection of items, created by the user |
| **Inbox** | Where items without a group are shown |
| **Trash** | Where deleted items wait before permanent removal [A] |
| **Library** | All the items and groups of one account |

## 5. Functional requirements

Priority: **Must** = needed for version 1; **Should** = wanted in version 1, can slip; **Could** = later.

### 5.1 Saving

| ID | Requirement | Priority |
|---|---|---|
| SAVE-1 | SaveForDidine appears in the Android share menu for links, images and videos. | Must |
| SAVE-2 | Sharing saves the item without any mandatory field. It goes to the group chosen while sharing (SAVE-4), or to the Inbox. | Must |
| SAVE-3 | After sharing, and choosing a group when there is a choice (SAVE-4), the user returns at once to the application they came from. A short confirmation appears over it, without waiting for an answer. | Must |
| SAVE-4 | When the library has groups, sharing shows a list: the Inbox (no group) first, then the groups in their order. One tap saves there. Without groups, saving is immediate. Going back saves nothing and says so. A link already saved moves to the group chosen; choosing the Inbox leaves it where it is. | Must |
| SAVE-5 | Several images and videos can be shared at once; each becomes one item. | Should |
| SAVE-6 | Without a network, the item is kept on the phone and sent when the connection returns. | Must [A] |
| SAVE-7 | When shared text contains a URL and other words, the URL is saved and the words are kept as a note. | Should |
| SAVE-8 | For a URL, the title and preview image are retrieved automatically. If that fails, the item is still saved and shows its address. | Should |
| SAVE-9 | If a URL is already in the library, the user is told and no duplicate is created. | Should |
| SAVE-10 | On the website, the user can paste a URL, or upload an image or a video. | Should |

### 5.2 Reviewing and opening

| ID | Requirement | Priority |
|---|---|---|
| VIEW-1 | Items are listed newest first, with preview, title, type and date. | Must |
| VIEW-2 | Opening a URL launches it in the default browser, or in the matching application if Android proposes one. | Must |
| VIEW-3 | Opening an image shows it full screen with zoom. Opening a video plays it full screen; when the browser or the phone cannot play it, a message says so and the video can be downloaded. | Must |
| VIEW-4 | The list can be filtered by group and by type. | Must |
| VIEW-5 | Search covers titles, addresses, notes and group names. | Should |
| VIEW-6 | The user can edit an item's title and note. | Should |
| VIEW-7 | The user can send an item to another application, or download an image or a video. | Could |

### 5.3 Groups

| ID | Requirement | Priority |
|---|---|---|
| GROUP-1 | The user can create, rename and delete a group. | Must |
| GROUP-2 | The user can move one item, or several selected items, to a group. | Must |
| GROUP-3 | An item belongs to one group at most. Moving it to another group removes it from the previous one. | Must |
| GROUP-4 | Deleting a group does not delete its items; they return to the Inbox. The confirmation message says so. | Must |
| GROUP-5 | Two groups in one library cannot have the same name. | Should |
| GROUP-6 | The user can change the order of groups. | Should |
| GROUP-7 | Groups can contain sub-groups. | Could |

### 5.4 Deleting

| ID | Requirement | Priority |
|---|---|---|
| DEL-1 | The user can delete one item or several selected items. | Must |
| DEL-2 | Deleted items go to the Trash and can be restored for 30 days [A]. | Should |
| DEL-3 | Emptying the Trash is permanent, asks for confirmation, and removes the image and video files from the server. | Should |

If the Trash is not delivered in version 1, DEL-1 must ask for confirmation.

### 5.5 Accounts and synchronisation

| ID | Requirement | Priority |
|---|---|---|
| ACC-1 | Access to the application and website requires signing in, through Keycloak. | Must |
| ACC-2 | The phone stays signed in until the user signs out or access is revoked. | Must |
| ACC-3 | All user management is done in Keycloak: creating, disabling and deleting accounts, passwords, sessions. There is no public registration [A]. | Must |
| ACC-4 | The administrator can reset a password and revoke a lost phone, in Keycloak. | Should |
| ACC-5 | Each user can change their own first name, last name and password on the website, without opening Keycloak. The current password is asked before changing it. There are no rules on the choice of a password: no minimum length, required characters, expiry or history. | Should |
| ACC-7 | Each user chooses the look of SaveForDidine among three themes, on the "My account" page. The choice applies to the website and the phone. | Should |
| ACC-6 | Two-factor authentication. Not offered by the application for now. | Later |
| SYNC-1 | A change made on the phone or the website appears on the other when it is next opened or refreshed. | Must |
| SYNC-2 | Items already loaded on the phone remain listed without a network; images already viewed remain visible. | Should |
| SYNC-3 | If one item is changed in two places, the latest change wins [A]. | Should |

### 5.6 Installing and updating the Android application

The application is distributed as an APK file, in two places: the website, after signing in, and the project's public Git repository.

| ID | Requirement | Priority |
|---|---|---|
| APK-1 | After signing in to the website, the user can download the current APK. The download is not offered to visitors who are not signed in. | Must |
| APK-2 | The download page shows the version and explains, in French and English, how to allow the installation on Android. | Must |
| APK-3 | The same APK is included in the contents of the public Git repository. | Must |
| APK-4 | The APK contains no password, key, personal data or server address. The user enters the server address at first sign-in. | Must |
| APK-5 | A new version installs over the previous one without losing items waiting to be sent. Every version is therefore signed with the same key. | Must |
| APK-6 | The application tells the user when a newer version is available on the server [A]. | Should |

Because the repository is public, anyone can obtain the APK. Signing in before the download is a convenience, not a protection: the data is protected by the accounts (section 5.5).

### 5.7 Access for AI assistants

Searching the library by AI chat will be specified later. Version 1 prepares the connection, using the MCP protocol.

| ID | Requirement | Priority |
|---|---|---|
| AI-1 | An AI assistant can connect to the server through MCP, after the user signs in and consents (OAuth, through Keycloak). | Must |
| AI-2 | The assistant can search the user's own library, with the same results as the search box. It cannot add, change or delete anything. | Must |
| AI-3 | This access is off until the administrator turns it on. | Must |
| AI-4 | The consent page says that the results are sent to the assistant's provider. | Must |

## 6. Main scenarios

**Installing.** Didine signs in to the website from her phone, downloads the APK and follows the instructions to install it. She enters the server address, signs in, and SaveForDidine is in her share menu.

**Saving a page.** Didine finds a recipe in her browser, taps Share, then SaveForDidine, then her "Cuisine" group. She is back on her page at once, with a short message saying it is saved. The recipe is in "Cuisine".

**Sorting on the PC.** Didine opens the website, selects eight items in the Inbox, and moves them to a new group, "Garden". The group is on her phone when she next opens the application.

**Finding an item.** Didine searches "lemon", sees the recipe, and opens it in her browser.

## 7. Screens

| Screen | Android | Website | Content |
|---|:---:|:---:|---|
| Sign in | ✓ | ✓ | Identifier, password; server address on Android |
| Save confirmation | ✓ | | Choice of group when there are groups; then a short message over the previous application; a card only for an error or a long save |
| Library | ✓ | ✓ | Items, filters, search, multiple selection |
| Groups | ✓ | ✓ | Groups with item counts, create, rename, delete, reorder |
| Item detail | ✓ | ✓ | Preview, title, note, group, open, delete |
| Trash | ✓ | ✓ | Restore, empty |
| Application download | | ✓ | Version, APK, installation instructions |

The sign-in page is provided by Keycloak, with the look of SaveForDidine. Account management uses Keycloak's own screens, and its administration console is not reachable from the internet.

Empty, loading, offline and error states must be designed for each screen that can show them.

## 8. Look and feel

### 8.1 Identity

The illustrations in [`didine-pictures`](../application/didine-pictures) set the tone: warm, personal and cheerful.

| File | Use |
|---|---|
| `didine-favicon.webp` | Android application icon, website favicon, README |
| `didine-portrait.webp` | Sign-in screen of the application and the website, README |
| `didine.webp` | Welcome screen and empty library, in the application and on the website, README |

These pictures are anonymous cartoon representations. They can be published in the repository, the APK and the website. They are converted to the sizes and formats each platform needs, without changing the drawing.

Three themes come from these pictures: **Turquoise** (default), **Garden** and **Photo album**. Each person chooses theirs (ACC-7). Colours, type and contrast are in [`DESIGN.md`](../DESIGN.md).

### 8.2 Design review

The request asks for the look and feel to be challenged with the [acceliance-ui-skills](https://git.acceliance.fr/Repository/Tree/8bbc99e5-3871-45ff-9219-4c8a07fc1cd7) repository. Its recommendations, applied to this project:

1. **Impeccable** is the main design skill, used to audit and polish the screens.
2. **Taste Skill** provides the rules against generic layouts and the checks at 1440, 768 and 390 pixels wide. Three artistic directions were proposed; José decided on 2026-12-20 to keep all three as themes.
3. The chosen colors, typography, spacing and motion are written to a design file at the project root, which applies to Android and web alike. It is named `DESIGN.md`.
4. **shadcn/ui** and **Motion** are its recommended base if the website is built with React. They were not needed: native elements cover the few components used. Fluid Functionalism is optional, as its licence is still to be checked.
5. Showy effects libraries are avoided: the repository itself advises against them in applications.

These component libraries target the web. The Android application follows the same design file with its own native components, unless a shared technology is chosen.

### 8.3 Usability

- Main actions are reachable with one hand on the phone.
- Text contrast meets WCAG 2.2 level AA; the website can be used with the keyboard.
- The Android application and the website are available in French and English. They follow the language of the phone or browser, and use French if it is neither of the two [A]. The user can change the language in the application [A]. Saved content is never translated.

## 9. Non-functional requirements

Figures are proposed targets [A].

| Topic | Requirement |
|---|---|
| Deployment | The server runs on Ubuntu with Docker and starts with one documented command. |
| Access | The server is reachable from the internet through a domain name, so the phone and the website work away from home without a VPN. |
| Persistence | Data and images survive an update or restart of the containers. |
| Backup | A documented procedure backs up and restores the database and images. It is tested before real use. |
| Security | All exchanges use HTTPS. Passwords are never stored in clear. Images are not reachable without signing in. |
| Sign-in protection | Repeated failed sign-in attempts are slowed down or blocked [A]. |
| Public repository | The Git repository contains no password, signing key, server configuration or saved content. Secrets are supplied at deployment. |
| Link previews | The server refuses to fetch addresses on its own private network when building a preview. |
| Privacy | Data stays on José's server, with no advertising or third-party tracking. Two exceptions: retrieving a preview contacts the saved site, and an AI assistant the user has connected receives the results it asks for. |
| No obfuscation | The code of the server, website and application is delivered without obfuscation. |
| Speed | The user is back in the previous application, with the save confirmed, within 2 seconds, with or without a network. |
| Volume | The library stays fluid with 10,000 items. |
| File size | Up to 20 MB per image and 100 MB per video; a clear message appears beyond that. |
| Disk space | The server's administrator can see the disk space used in total and per person, with a command or in Cockpit. It shows sizes and numbers of items, never what was saved. |
| Compatibility | Android 10 or later; current versions of Chrome, Edge and Firefox. |
| Extensibility | A new item type can be added without changing existing items. |

## 10. Version 1 acceptance

Version 1 is accepted when:

1. a link and an image can each be saved from another Android application through the share menu;
2. an item saved in airplane mode reaches the server after reconnection, once only;
3. items saved on the phone over the mobile network can be seen and opened on the PC;
4. a group can be created, filled, renamed and deleted without losing any item;
5. an item deleted on one side disappears from the other;
6. the server is installed on a clean Ubuntu machine by following the documentation alone;
7. a backup is restored successfully;
8. nothing in a library is accessible without signing in, or from another account;
9. every screen and message is available in French and in English;
10. the APK downloaded from the website after signing in installs on Didine's phone, and a later version installs over it without data loss;
11. the public repository contains the APK, and no secret in its files or history;
12. the design review in section 8.2 has been done and its major findings fixed;
13. an AI assistant connects with OAuth and finds only the items of the person who signed in.

## 11. Open questions

| # | Question | Assumed in this draft | Impact if different |
|---|---|---|---|
| Q1 | Which formats should come next? | None decided | Sets the priorities after version 1 |
| Q2 | What should AI chat search do beyond the search box? | To be specified later | Adds tools to the MCP access |

These questions do not block development. The technical choices are in the [technical design](technical-design.md).
