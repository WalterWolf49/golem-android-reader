# Releasing

Releases are built by GitHub Actions (`.github/workflows/release.yml`) only when you
publish a GitHub Release. Pushing a tag or saving a draft release does not trigger it.
The workflow runs the tests, builds an AAB and an APK signed with the upload key,
attaches both to the release and, if configured, uploads the AAB to Google Play.

## One-time setup

### 1. Create the upload key

Run this on your own computer and keep the file and passwords safe, e.g. in a password
manager. Never commit it.

```bash
keytool -genkeypair -v -keystore upload-keystore.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

This is the *upload* key only. With Play App Signing (mandatory for new apps), Google
holds the key that signs what users install, and a lost upload key can be reset
through Play Console support.

### 2. Add GitHub secrets

In the repository: Settings → Secrets and variables → Actions → New repository secret.

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | output of `base64 -w0 upload-keystore.jks` (macOS: `base64 -i upload-keystore.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| `ANDROID_KEY_ALIAS` | `upload` (or the alias you chose) |
| `ANDROID_KEY_PASSWORD` | key password |
| `PLAY_SERVICE_ACCOUNT_JSON` | optional, see step 4 |

### 3. First upload to Play (manual)

Google Play only accepts API uploads for an app that already exists in Play Console with
one uploaded build.

1. Create the app in Play Console with package name `tech.yves.inofficialgolem`.
2. Publish a GitHub Release (see below) and download `app-release.aab` from it once the
   workflow has finished.
3. Upload it by hand, e.g. to the internal testing or closed testing track. Play Console
   enrols the app in Play App Signing at this point.

### 4. Automatic Play uploads (optional)

1. In Google Cloud Console, create a service account in any project and create a JSON
   key for it. Enable the *Google Play Android Developer API* for that project.
2. In Play Console → Users and permissions, invite the service account's email address
   and give it release permissions for this app.
3. Store the full JSON file content in the `PLAY_SERVICE_ACCOUNT_JSON` secret.

From then on, every release is uploaded to the **internal** track as a **draft**:
review it and roll it out (or promote it to another track) in Play Console.
Releases marked as **pre-release** on GitHub are built and attached as usual but are not
uploaded to Play. Turning a pre-release into a full release later does not start a new
build; upload its AAB by hand, or publish a new release instead.

## Making a release

1. Bump `versionCode` (must increase for every Play upload) and `versionName` in
   `app/build.gradle`. `versionName` has the form `<major>.<versionCode>.<hotfix>`,
   e.g. `2.151.0`: set the middle part to the new `versionCode` and the hotfix to `0`.
2. Add release notes as `metadata/en-US/changelogs/<versionCode>.txt` and
   `metadata/de-DE/changelogs/<versionCode>.txt` (Play limit: 500 characters). They
   become Play's "What's new".
3. Commit and push to `master`.
4. On GitHub, open Releases → Draft a new release. Choose or create the tag
   `v<versionName>` (e.g. `v2.151.0`) on `master`, write the release notes, and click
   **Publish release**. (Saving as a draft does not start a build.)
5. The workflow attaches `app-release.aab` and `app-release.apk` to the release after a
   few minutes. It fails without building if the tag does not match `versionName`.

## Signing a release locally

Create `keystore.properties` in the repository root (it is git-ignored):

```properties
ANDROID_KEYSTORE_PATH=/absolute/path/to/upload-keystore.jks
ANDROID_KEYSTORE_PASSWORD=...
ANDROID_KEY_ALIAS=upload
ANDROID_KEY_PASSWORD=...
```

Then run `./gradlew bundleRelease`. Without the file (or the same environment variables),
release builds are produced unsigned.
