# Android application

Kotlin and Jetpack Compose. Runs on Android 10 and later.

## Build

Open this folder in Android Studio, or use a command line with a JDK 21 or later:

```
./gradlew testDebugUnitTest lintTrial assembleTrial
```

| Build | For | Signed with |
|---|---|---|
| `debug` | Development. The only one that accepts a server on `http://localhost` | The debug key of the PC |
| `trial` | Trying the real application, with its speed | The debug key of the PC |
| `release` | Publishing | The signing key, see below |

`trial` installs beside the published application. With both on one phone, Android asks which one to use at the end of the sign-in.

## Try it with the development server

With the [server running on the PC](../../deploy/README.md) and a phone or an emulator connected:

```
adb reverse tcp:8095 tcp:8095
./gradlew installDebug
```

The server address to type is `http://localhost:8095`.

## Release

Each step below is done on José's PC, where the key is.

An application can only be updated by a version signed with the same key. **If the key is lost, everyone must uninstall the application and install another one.** Keep a copy of the key and its passwords away from this PC.

1. Create the key, once, outside this folder:

   ```
   keytool -genkeypair -v -keystore savefordidine.keystore -alias savefordidine -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Describe it in `application/android/keystore.properties`. Git ignores this file:

   ```
   storeFile=C:/path/to/savefordidine.keystore
   storePassword=...
   keyAlias=savefordidine
   keyPassword=...
   ```

3. Increase `versionCode` and `versionName` in `app/build.gradle.kts`.
4. From the root of the repository, run [`build/build-apk.ps1`](../../build/README.md#android-application-to-deployapk) with what is new in both languages. It runs the tests, builds `app/build/outputs/apk/release/app-release.apk`, checks with `apksigner` that it is signed with the same certificate as the previous release, and saves it in `deploy/apk`. It refuses a version that is not higher than the previous one.

   ```
   .\build\build-apk.ps1 -Fr "Nouveautés" -En "What's new"
   ```

5. Commit `deploy/apk/savefordidine.apk` and `deploy/apk/version.json`, then deploy the server with `deploy/deploy.ps1`, which sends the APK. The website's download page offers the new version, and the application tells people that it exists.

Without `keystore.properties`, the script stops: an unsigned release is refused by every phone.
