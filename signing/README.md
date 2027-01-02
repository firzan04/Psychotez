# Signing

| Build | Key | App id |
| --- | --- | --- |
| Debug, and release without secrets | `debug.keystore` in this folder | `com.assessforge.proedge.debug` |
| Release with secrets | your own key, never in this repository | `com.assessforge.proedge` |

`debug.keystore` is public on purpose. It holds Android's standard debug key with the standard password that the
Android Gradle Plugin fills in by itself, so every computer signs alike and a new test build installs over the
old one. It proves nothing about who made an APK. That is why builds signed with it carry `.debug` in their id
and live next to the real app instead of replacing it.

## Your own release key

1. Make a key on your own computer. The command asks for a password; choose a new one that you use nowhere else.

   ```
   keytool -genkeypair -v -keystore assessforge-release.jks -storetype PKCS12 -alias assessforge -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Keep the file and the password in a safe place, outside this folder. Without them no later version can update
   the installed app.
3. Turn the file into text. Linux: `base64 -w0 assessforge-release.jks`. macOS: `base64 -i assessforge-release.jks`.
   Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("assessforge-release.jks"))`.
4. On GitHub, open Settings, Secrets and variables, Actions, and add four repository secrets:

   | Secret | Value |
   | --- | --- |
   | `KEYSTORE_BASE64` | the text from step 3 |
   | `KEYSTORE_PASSWORD` | the password from step 1 |
   | `KEY_ALIAS` | `assessforge` |
   | `KEY_PASSWORD` | the same password (a PKCS12 file has only one) |

The next run of the workflow on `main` signs the release with it. For a signed build on your own computer, set
`KEYSTORE_FILE` (a path) and the last three names as environment variables and run `build_apk.sh` or `build_apk.bat`.
