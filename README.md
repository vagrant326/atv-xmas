# atv-xmas

Christmas-light programmes for a Philips TV's Ambilight, run by an app on the TV itself — no
laptop, no phone left switched on. Start a show, leave the app, play Spotify, switch the picture
off; the lights keep going.

Built for and tested against a 55OLED856/12 (Android TV 11, JointSpace API 6.1), whose Ambilight
has 19 zones: 3 left, 7 top, 3 right, 6 bottom.

## What it does

- Eleven programmes, in the spirit of a light-string controller: steady, flash, waves,
  sequential, slow glow, chase, breathe, twinkle, crossfade, rainbow and all of them in turn.
- Five colour sets, three tempos, three brightness levels. Changes reach the wall on the next
  frame.
- **Your own Ambilight always comes back.** Before the first frame the app saves the TV's
  Ambilight power, mode and style; when the show ends it puts them back and reads the TV again
  to check. If the show ends without that — power cut, process killed, an update — the saved copy
  survives and is restored on the next boot, app update or app start.

## How it talks to the TV

The TV's JointSpace API (`https://<tv>:1926/6/…`, digest auth after a one-time PIN pairing), the
same one the remote-control apps use. The app reaches it on loopback, or on the TV's own LAN
address if loopback does not answer. `POST ambilight/mode {"current":"manual"}` plus
`POST ambilight/cached` paints the zones; the mode is reasserted every ten seconds because the
TV drops back to its own on source changes.

`core` holds everything that can be tested without a TV: the programmes, the frame JSON, digest
auth and the pairing signature.

## Building

The toolchain lives in the programme's container, as for the keyboards:

```
MSYS_NO_PATHCONV=1 docker compose -f ../docker/compose.yaml run --rm -w /work/atv-xmas dev ./gradlew check lint assembleDevDebug
```

## Releases

Same channels as the keyboards. A push to `develop` publishes `atv-xmas-dev.apk` (a separate
"dev" app with an amber logo) under `dev-x.y.z` and the rolling `latest-dev` tag; a push to `main`
publishes `atv-xmas.apk` under `vx.y.0` and `latest`. The app's update screen installs from its
own channel only.

### Signing key (once)

The repository has its own key, never shared with the other repos. Generate it in the container
from the programme root, typing the password yourself:

```
docker compose -f docker/compose.yaml run --rm dev keytool -genkeypair -keystore keys/release-xmas.jks -storetype PKCS12 -alias atv -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=atv-xmas"
```

Then add three repository secrets on GitHub (Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | the `.jks` file in base64: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("keys\release-xmas.jks"))` |
| `KEYSTORE_PASSWORD` | the password you typed |
| `KEY_PASSWORD` | the same password (PKCS12 has one) |

`KEY_ALIAS` is fixed to `atv` in the workflow. To check a password before blaming the secret:
`docker compose -f docker/compose.yaml run --rm dev keytool -list -keystore keys/release-xmas.jks`.
