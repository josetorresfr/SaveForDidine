# Published application

`savefordidine.apk` is the current release of the Android application, signed with José's key, and `version.json` describes it. The server offers both, after signing in, on the website's download page; the application uses `version.json` to know when a newer version exists.

Only real releases are put here, with `python apk/publish.py`: see [the Android README](../android/README.md#release). Until the first one, the download page says that no version is available yet.
