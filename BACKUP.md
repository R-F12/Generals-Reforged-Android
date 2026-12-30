# Backup branch - Android release signing

This branch holds no source. It exists so the Android release signing material survives the loss of
any one machine, and so the published key can be recovered from the repository itself.

| | |
|---|---|
| Archive | `Generals.backup.zip` (26 KB) |
| Keystore inside | `generals-release.jks` - PKCS12, RSA 4096, `SHA256withRSA`, valid to 2054-05-17 |
| Alias | `zhreforged-release` |
| SHA-256 certificate fingerprint | `F5:0F:2A:49:AF:BD:5A:B5:43:1D:63:B2:5B:77:68:D5:8E:27:51:0C:30:68:E1:9E:E1:BD:63:14:0F:96:54:D3` |
| Password inside | none |

The archive contains the keystore, its certificate, the keystore's SHA-256, `ANDROID_BUILD.md` and
`docs/android/RELEASE-SIGNING.md`. It deliberately contains **no password**: the keystore is
encrypted by PKCS12 with a 48-character random password held in a password manager and in the
repository secrets (`ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_PASSWORD`, identical for PKCS12).
Without that password the archive cannot sign anything.

Restore and verify:

```bash
unzip Generals.backup.zip -d zh-release-signing
cd zh-release-signing
sha256sum -c generals-release.jks.sha256
keytool -list -v -keystore generals-release.jks -alias zhreforged-release
base64 -w0 generals-release.jks            # reproduces ANDROID_KEYSTORE_BASE64
```

The full runbook - secret names, local signing, verification of a built APK, recovery and rotation -
is `docs/android/RELEASE-SIGNING.md` inside the archive, and on the
`setup/android-release-signing-bootstrap` branch.

This branch is safe to delete **once a second copy of the archive and the password exists
elsewhere**: it is a copy, not the only one. Keep the repository private while it lives here - in a
public repository this file would hand the application's signing identity to anyone who obtained the
password.
