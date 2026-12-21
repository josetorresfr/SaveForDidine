# Published Android application

`savefordidine.apk` is the current release of the Android application, signed with the maintainer's key, and `version.json` describes it: version, SHA-256 checksum, what is new in French and English.

- **Made by** [`build/build-apk.ps1`](../../build/README.md#android-application-to-deployapk). Never copy an APK here by hand.
- **Sent to the server by** [`deploy/deploy.ps1`](../deploy.ps1), into `~/savefordidine/deploy/apk`.
- **Offered by** the server, which reads this folder (`compose.yaml` mounts it in the `api` container): the website's download page, for signed-in people only, and the new-version notice of the application. The server offers the file only if its checksum matches `version.json`.

Until the first release, this folder holds only this file, and the download page says that no version is available yet.
