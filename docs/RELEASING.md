# Releasing

The release key is **not** in this repo and must never be committed.

| | |
|---|---|
| Keystore | `ginger-release.jks` (RSA 4096, SHA256withRSA, valid to 2054-05-09) |
| Alias | `gingerclient` |
| Cert SHA-256 | `57:31:47:8A:28:CF:AD:64:56:E8:1F:AD:C2:46:7D:9A:E9:B5:A0:B7:2F:04:12:D7:27:EC:D8:F1:2F:65:A5:28` |
| First used | v0.1.0 |

The store password and key password live with the maintainer. Losing them means every
installed copy has to be uninstalled before it can be updated (Android rejects an APK
signed by a different key), so back the keystore up somewhere durable.

## Build

Signing is read from the environment; without it the release variant is simply unsigned
and the build still succeeds (CI only builds debug).

```bash
export GINGER_KEYSTORE=/path/to/ginger-release.jks
export GINGER_KEYSTORE_PASSWORD=...
export GINGER_KEY_PASSWORD=...        # defaults to the store password
export GINGER_KEY_ALIAS=gingerclient  # defaults to gingerclient
./gradlew :app:assembleRelease :app:assembleDebug
```

`-PGINGER_KEYSTORE=...` works the same way if you would rather not export variables.

## Verify before publishing

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
dexdump -f <(unzip -p app/build/outputs/apk/release/app-release.apk classes.dex) | grep -E \
  'Lcom/ginger/client/(NativeMenu|core/NativeBridge|studio/StudioNative);'
```

The second check is not optional: minification renamed `NativeMenu` and `StudioNative`
in the first signed build and their JNI symbols silently stopped resolving. The keeps in
`app/proguard-rules.pro` pin them, and all three names must appear in the release dex.

## Tag and publish

```bash
git tag -a vX.Y.Z -m "GingerClient X.Y.Z" && git push origin vX.Y.Z
gh release create vX.Y.Z \
  GingerClient-vX.Y.Z-release.apk GingerClient-vX.Y.Z-debug.apk SHA256SUMS.txt \
  --title "GingerClient vX.Y.Z" --notes-file notes.md
```
