# Build

For the maintainer, on a Windows PC: the scripts that turn the source code of [`application/`](../application/README.md) into what a server installs. People who only install a server never need this folder: they use [`deploy/`](../deploy/README.md) and the published images.

| File | What it does | Result |
|---|---|---|
| [`build-server.ps1`](build-server.ps1) | Tests the website, builds the `api` and `web` images for Intel/AMD and ARM servers, and publishes them | `josetorrescourriel/savefordidine-api` and `josetorrescourriel/savefordidine-web` on [Docker Hub](https://hub.docker.com/u/josetorrescourriel), public |
| [`build-apk.ps1`](build-apk.ps1) | Tests the Android application, builds the signed release, checks its signature | `deploy/apk/savefordidine.apk` and `deploy/apk/version.json` |
| [`publish_apk.py`](publish_apk.py) | Used by `build-apk.ps1`: copies the APK into `deploy/apk` and describes it in `version.json` | |

Run them from the root of the repository. If Windows refuses to run a script, start it with `powershell -ExecutionPolicy Bypass -File <script> ...`.

## Server images, to Docker Hub

Needs Docker Desktop and Node.js 24, and the Docker Hub account `josetorrescourriel`.

1. Check that the GitHub checks passed for the commit: the server, Android and end-to-end tests run there, not here.
2. Write the new version in [`deploy/compose.yaml`](../deploy/compose.yaml), in both `image:` lines (`${SFD_VERSION:-0.2.0}`), and commit.
3. Sign in to Docker Hub once on the PC: `docker login`.
4. Try, then publish:

```powershell
.\build\build-server.ps1 0.2.0 -DryRun
```

```powershell
.\build\build-server.ps1 0.2.0
```

The script refuses to run with uncommitted changes, or to publish a version that already exists: a published version never changes. Each image gets two tags, the version and `latest`. Then tag the commit, so that people can get the files that match the images:

```powershell
git tag v0.2.0; git push origin v0.2.0
```

Servers get the new images at their next `deploy/deploy.ps1`.

## Android application, to deploy/apk

Needs Android Studio (for its Java and SDK) and Python 3, and the signing key described in `application/android/keystore.properties`: see [Release](../application/android/README.md#release). **Without the same key, phones refuse the update.**

1. Increase `versionCode` and `versionName` in `application/android/app/build.gradle.kts`.
2. Build, with what is new in both languages:

```powershell
.\build\build-apk.ps1 -Fr "Recherche plus rapide" -En "Faster search"
```

It runs the unit tests, builds the release, checks that it is signed with the same key as the APK already in `deploy/apk`, and refuses a version that is not higher than that one.

3. Commit `deploy/apk/savefordidine.apk` and `deploy/apk/version.json`.
4. Run `deploy/deploy.ps1`: it sends the APK to the server. The website's download page offers it, and the application tells people that a new version exists.
