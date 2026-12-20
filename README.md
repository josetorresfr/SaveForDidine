<p align="center">
  <img src="didine-pictures/didine-favicon.webp" alt="SaveForDidine icon: cartoon of Didine with sunglasses on her head" width="160">
</p>

<h1 align="center">SaveForDidine</h1>

<p align="center">Save links and images from your phone, and find them again on your phone or PC.</p>

> **Status:** version 1, ready on the development side. It now needs a trial on Didine's phone and the first signed APK ([where it stands](specifications/rollout-plan-progess.md#the-13-acceptance-points)). The server and the website work: accounts, links, images, groups, search and Trash. The [Android application](android/README.md) offers the same functions as the website, and saves links and images even without a network. Links get their title and picture from the site, and the website offers the application to signed-in people. An AI assistant can search a library, once the administrator turns it on ([deployment](deploy/README.md#search-by-an-ai-assistant)).

## Why

<img src="didine-pictures/didine-portrait.webp" alt="Cartoon portrait of Didine smiling" width="200" align="right">

Didine finds plenty of good things on the web. Until now, she saved them by sending them to a WhatsApp conversation, where they got lost among the messages.

SaveForDidine gives them a proper home, and saving stays as quick as sharing a message.

<br clear="right">

## What it does

- **Save** a link or an image from the Android share menu, even without a network
- **Find and open** saved items on the phone or on the website
- **Sort** items into groups
- **Delete** what is no longer needed
- **Keep it private:** each person has their own account and library
- **Speak French and English**

## How it is delivered

| Part | Delivery |
|---|---|
| Android application | An APK, downloadable from the website after signing in and included in this repository |
| Website | Any current version of Chrome, Edge or Firefox |
| Server | Self-hosted on Ubuntu with Docker, reachable through a domain name over HTTPS |

## Installing the server

A PowerShell script installs and updates an Ubuntu server from a Windows PC, over SSH:

```powershell
.\deploy\deploy.ps1 savefordidine.example.org -SshUser ubuntu -Build
```

**SSH keys must be set up first:** the private key on the Windows PC, its public key on the Ubuntu server. The
[installation guide](deploy/README.md#ssh-keys) explains how, with the other requirements.

## Documentation

- [Installation guide](deploy/README.md)
- [Functional specification](specifications/functional-specification.md)
- [Technical design](specifications/technical-design.md)
- [Rollout plan](specifications/rollout-plan.md) and [progress](specifications/rollout-plan-progess.md)
- [Design review](specifications/design-review.md)
- [Android application](android/README.md)
- [Initial request](initial_prompt.md)

<p align="center">
  <img src="didine-pictures/didine.webp" alt="Cartoon of Didine in a garden" width="260">
</p>
