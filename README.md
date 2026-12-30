<p align="center">
  <img src="application/didine-pictures/didine.webp" alt="Cartoon of Didine in a garden" width="260">
</p>

<h1 align="center">SaveForDidine</h1>

<p align="center">Save links, images and videos from your phone, and find them again on your phone or PC.</p>

<div align="center">

[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)](application/android/README.md)
[![Website](https://img.shields.io/badge/website-React%2019-087EA4?logo=react&logoColor=white)](application/web/README.md)
[![Docker Hub images](https://img.shields.io/badge/images-Docker%20Hub-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/u/josetorrescourriel)
[![CI](https://github.com/josetorresfr/SaveForDidine/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/josetorresfr/SaveForDidine/actions/workflows/ci.yml)
[![Last commit](https://img.shields.io/github/last-commit/josetorresfr/SaveForDidine?label=last%20commit)](https://github.com/josetorresfr/SaveForDidine/commits/main)

[![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)](application/android/README.md)
[![FastAPI](https://img.shields.io/badge/API-FastAPI-009688?logo=fastapi&logoColor=white)](application/server/README.md)
[![PostgreSQL](https://img.shields.io/badge/database-PostgreSQL%2018-4169E1?logo=postgresql&logoColor=white)](deploy/compose.yaml)
[![Keycloak](https://img.shields.io/badge/accounts-Keycloak-4D4D4D?logo=keycloak&logoColor=white)](application/keycloak/README.md)

</div>

> **Status:** version 1, ready on the development side. It now needs a trial on Didine's phone and the first signed APK ([where it stands](specifications/rollout-plan-progess.md#the-13-acceptance-points)). The server and the website work: accounts, links, images, videos, groups, search and Trash. The [Android application](application/android/README.md) offers the same functions as the website, and saves links, images and videos even without a network. Links get their title and picture from the site, and the website offers the application to signed-in people. An AI assistant can search a library, once the administrator turns it on ([deployment](deploy/README.md#search-by-an-ai-assistant)).

## Why

<img src="application/didine-pictures/didine-portrait.webp" alt="Cartoon portrait of Didine smiling" width="200" align="right">

Didine finds plenty of good things on the web. Until now, she saved them by sending them to a WhatsApp conversation, where they got lost among the messages.

SaveForDidine gives them a proper home, and saving stays as quick as sharing a message.

### A few facts about Didine, the project's only official customer

- Her sunglasses live on top of her head, never on her nose. She has been looking for them there since 2014.
- She finds a great recipe, a great dress and a great article before breakfast. She has read none of them yet: that is what saving is for.
- Her WhatsApp conversation with herself held more links than messages, and more messages than any conversation with her husband.
- She is the reason this project has a design review, a rollout plan and thirteen acceptance points. Her husband calls it love; she calls it "it's just an app, right?".
- Her feedback is quick, honest and final. The acceptance tests are nothing next to her raised eyebrow.

<br clear="right">

## What it does

- **Save** a link, an image or a video from the Android share menu, even without a network
- **Find and open** saved items on the phone or on the website
- **Sort** items into groups
- **Delete** what is no longer needed
- **Keep it private:** each person has their own account and library
- **Speak French and English**

## How it is delivered

| Part | Delivery |
|---|---|
| Android application | An APK, downloadable from the website after signing in |
| Website | Any current version of Chrome, Edge or Firefox |
| Server | Self-hosted on Ubuntu with Docker, reachable through a domain name over HTTPS. Its images are on [Docker Hub](https://hub.docker.com/u/josetorrescourriel) |

## What is in this repository

| Folder | Contents |
|---|---|
| [`application/`](application/README.md) | The source code: server, website, Android application, Keycloak settings, tests, pictures |
| [`build/`](build/README.md) | For the maintainer: builds the server images and publishes them on Docker Hub, builds the signed APK into `deploy/apk` |
| [`deploy/`](deploy/README.md) | Everything a server needs: the script that installs it on your Ubuntu server, the Compose files, and the APK in `deploy/apk` |
| [`specifications/`](specifications/README.md) | Specification, technical design, rollout plan and its progress |

You only need `deploy/` to install your own server. `build/` is for the person who publishes new versions.

## Installing your own server, with the images of Docker Hub

The server runs as Docker containers. Its two own images, `josetorrescourriel/savefordidine-api` and
`josetorrescourriel/savefordidine-web`, are published on [Docker Hub](https://hub.docker.com/u/josetorrescourriel):
your server downloads them, so nothing needs to be built. The other images (Keycloak, PostgreSQL, oauth2-proxy,
Caddy) come from their own publishers.

A PowerShell script, run on your Windows PC, does the whole installation on the server over SSH. It never asks for a
password and never needs you to type a command on the server, apart from installing Docker once.

> To build both images on the server from the source code instead, add `-Build` to the command of step 5. It takes a
> few minutes and about 4 GB of memory.

### 1. What you need

- **An Ubuntu server** (a current LTS version, Intel/AMD or ARM, 4 GB of memory), reachable from the internet on ports 80 and 443
- **A domain name**, for example `savefordidine.example.org`, whose DNS record points to the server's address
- **A Windows PC** with PowerShell and OpenSSH, both included in Windows 10 and 11, and [Git](https://git-scm.com/download/win)

### 2. Install Docker on the server, once

Connect to the server with the password or key your hosting provider gave you, then:

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker ubuntu    # your account name instead of "ubuntu"; sign in again afterwards
```

Python 3, also needed, is already part of Ubuntu.

### 3. Set up SSH keys between the PC and the server

The script signs in with a key, never with a password. In PowerShell, on the PC:

```powershell
ssh-keygen -t ed25519
```

Skip this first command if `%USERPROFILE%\.ssh\id_ed25519` already exists: never overwrite a key. Then copy the
**public** key to the server (this asks for the server password one last time) and check that it works:

```powershell
Get-Content $env:USERPROFILE\.ssh\id_ed25519.pub | ssh ubuntu@savefordidine.example.org "umask 077; mkdir -p .ssh; tr -d '\r' >> .ssh/authorized_keys"
```

```powershell
ssh -o BatchMode=yes ubuntu@savefordidine.example.org "echo ok"
```

The last command must answer `ok` without asking anything. [More about SSH keys](deploy/README.md#ssh-keys).

### 4. Get this repository on the PC

```powershell
git clone https://github.com/josetorresfr/SaveForDidine.git
```

```powershell
cd SaveForDidine
```

### 5. Install

```powershell
.\deploy\deploy.ps1 savefordidine.example.org -SshUser ubuntu
```

With your own domain name and server account. The script:

1. checks the DNS record, the SSH key and Docker on the server
2. sends `deploy/` (Compose files and the Android application) and `application/keycloak/` to `~/savefordidine` on the server
3. creates `~/savefordidine/deploy/.env` there, with random passwords and secrets, the first time only
4. downloads the images from Docker Hub
5. copies the databases to `~/savefordidine/backups`, when it is an update
6. starts everything, then checks that `https://savefordidine.example.org` answers

Caddy, started with the rest, obtains the HTTPS certificate by itself. If the server already has a reverse proxy
(Apache, nginx...), add `-ExistingProxy` and send your domain to `127.0.0.1:8095`. If Windows refuses to run the
script, start it with `powershell -ExecutionPolicy Bypass -File .\deploy\deploy.ps1 savefordidine.example.org -SshUser ubuntu`.

### 6. Create the accounts

Nobody can sign up alone: you create one account per person in the Keycloak administration console, which only listens
on the server. Follow [Accounts](deploy/README.md#accounts).

### 7. Install the application on the phones

Each person signs in on the website from their phone and opens the **Download** page: it offers the APK sent by the
script, with the installation steps. The application then tells them when a newer version exists.

### Updating

Get the new version of this repository and run the same command again. Secrets and data stay on the server, and the
databases are copied first.

```powershell
git pull
```

```powershell
.\deploy\deploy.ps1 savefordidine.example.org -SshUser ubuntu
```

Backups, restoring, the disk space used, and the search by an AI assistant are explained in the [installation guide](deploy/README.md).

## Documentation

- [Installation guide](deploy/README.md)
- [Building and publishing a version](build/README.md)
- [Source code](application/README.md), and the [Android application](application/android/README.md)
- [Functional specification](specifications/functional-specification.md)
- [Technical design](specifications/technical-design.md)
- [Rollout plan](specifications/rollout-plan.md) and [progress](specifications/rollout-plan-progess.md)
- [Design review](specifications/design-review.md)
- [Look and feel](DESIGN.md)
