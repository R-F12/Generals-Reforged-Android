# The Android release signing key

The release variant is signed with a key that lives in four repository secrets, and the four
`ZH_RELEASE_*` values `.github/actions/android-release-signing` exports from them are what
`android/app/build.gradle.kts` signs with. `ANDROID_BUILD.md` describes how the pipeline uses them.
This page records which key that is, how to make another one, and what its expiry means.

Nothing here is secret: the alias, the certificate and its fingerprints are all readable from any
APK the key signs. The keystore file and its password are not, and neither is ever committed.

## The key in use

| | |
|---|---|
| Keystore file | `generals-release-v2.p12`, held outside the repository |
| Store type | PKCS12 |
| Alias | `zhreforged-release-v2` |
| Key | RSA, 4096 bits |
| Certificate signature | `SHA256withRSA` |
| Certificate SHA-256 | `0d3ee9025cb491d0031b0bbd54324aae6ad29b34ad79d92e59d3038f4034788f` |
| Valid from | 2027-01-01T15:53:17Z |
| Valid until | 2028-01-01T15:53:17Z (365 days) |

The certificate is self-signed, version 3, with a chain length of one, which is what Android expects
of a signing key: nothing issues it and nothing needs to.

The fingerprint above is written without colons and in lower case because that is the spelling
`BuildConfig.EXPECTED_SIGNERS` compares against, and the spelling `apksigner` and
`android-packages.sh` print. `keytool -list -v` prints the same digest in upper case, separated by
colons, as `SHA256:`.

## Making a key

```sh
# The password is written to a file first: a password on a command line is a password in the
# shell history and in the process list. chmod 600 on the file, and delete it afterwards.
python3 -c 'import secrets,string,pathlib; a=string.ascii_letters+string.digits+"!#%+-.@^_~"; \
pathlib.Path("store.pass").write_text("".join(secrets.choice(a) for _ in range(48)))'
chmod 600 store.pass

keytool -genkeypair -v \
  -keystore generals-release-v2.p12 -storetype PKCS12 \
  -alias zhreforged-release-v2 \
  -keyalg RSA -keysize 4096 -sigalg SHA256withRSA \
  -validity 365 \
  -dname "CN=Generals Reforged Android Release V2, OU=Android Release Signing, O=Generals Reforged, C=US" \
  -storepass:file store.pass -keypass:file store.pass
```

`keytool` accepts no password on its command line only through `-storepass:file` and
`-keypass:file`; without them it prompts, which is the other safe way to give it one. A PKCS12
store has one password for the store and for the key inside it, so the two files are the same file
and `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_PASSWORD` hold the same value.

Keep the result outside the checkout. A `.p12` in the tree is one `git add -A` away from being
published, and a signing key that has been published cannot be unpublished.

## Secrets

Add these four to the repository by hand, under Settings → Secrets and variables → Actions, or with
`gh secret set <name>` prompted rather than given on the command line. They are never committed,
printed, or uploaded as an artifact.

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 generals-release-v2.p12` |
| `ANDROID_KEYSTORE_PASSWORD` | the store password |
| `ANDROID_KEY_ALIAS` | `zhreforged-release-v2` |
| `ANDROID_KEY_PASSWORD` | the key password, the store's own for PKCS12 |

Replacing them replaces the key every later release is signed with, so set all four together: three
new values and one old one is a job that fails in `android-release-signing`, which is the failure
that costs a few seconds rather than the one that publishes an unupgradable APK.

## What the expiry means

Android reads the signing certificate's validity when it installs a package, so a build signed with
this key stops installing after 2028-01-01T15:53:17Z, and packages already installed stay installed
and stay updatable only by a key they accept.

The installed players' upgrades depend on the key staying the same. A package signed by a different
key is refused by Android as an update and must be uninstalled first, and `BuildConfig.EXPECTED_SIGNERS`
refuses it at run time as well, because every build carries its signer's digest and a build signed by
another key carries another digest. So the key is replaced deliberately, long before its expiry, with
whatever the store's own signing plan is - and the old key is kept rather than deleted, because a
keystore that still exists can still sign an update to the installations it started.
