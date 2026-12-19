# Health Bridge

Send health data from Pebble watchapps and from automations such as Tasker to Android's Health Connect, and from there to Google Health and other apps. Formerly *Health Bridge*.

```
Pebble watchapp  →  Pebble app  ─┐
Tasker, MacroDroid, Home Assistant ─┴→  Health Bridge  →  Health Connect  →  Google Health
```

- **For watchapp developers:** copy two C files, add a few lines to `package.json`, call `health_bridge_add(HB_HYDRATION, 250)`.
- **For automations:** one broadcast intent with a key, a type and a value.
- **Works offline:** entries made without a phone are kept on the watch and sent later with their original time.
- **Corrections:** an amount can be taken back, and the record in Health Connect shrinks or disappears.
- **No duplicates:** repeated deliveries are recognised.
- **8 languages:** English, German, French, Spanish, Italian, Portuguese, Simplified and Traditional Chinese. Corrections from native speakers are welcome.
- **Private:** the app has no internet permission, only writes, and every source needs your approval.

First supported watchapp: [AquaCave](https://apps.repebble.com/5154b0840c7747f7aba1053e), a water tracker.

## Install

Requires Android 9 or later and Health Connect (built into Android 14 and later). Pebble watchapps also need a current version of the [Pebble app](https://github.com/coredevices/mobileapp).

1. Download the APK from [Releases](https://github.com/semagess/pebble-health-bridge/releases) and install it.
2. Open Health Bridge and allow writing to Health Connect.
3. Log something in a supported watchapp. If the Pebble app asks whether the watchapp may use the bridge, allow it. Then open Health Bridge again and allow the watchapp.
4. In the Google Health app, open **Connections**, then **Partner apps**, set up the sync with Health Connect and select the data types.

Steps, heart rate, sleep and workouts recorded by the watch itself do not need this bridge. The Pebble app has its own setting, *Sync to Health Connect*.

## Automations

In Health Bridge, tap **Add automation** and give it a name. The app shows a key, which every entry of that automation must carry. Switching the automation off in the app blocks its key.

Send a broadcast intent:

| | |
|---|---|
| Action | `de.gessm.healthbridge.ADD` |
| Package | `de.gessm.healthbridge` |

| Extra | Required | Meaning |
|---|---|---|
| `key` | yes | the key shown in the app |
| `type` | yes | a name from the table below in lower case, such as `hydration` or `resting_heart_rate`, or its number |
| `value` | yes, except for `sleep` | in the unit of the type, decimals are rounded |
| `value2` | for `blood_pressure` | diastolic pressure |
| `end` | no | Unix time in seconds, default now |
| `duration` | no | seconds before `end`, needed for `sleep` and `exercise` |
| `subtract` | no | `true` takes an amount back, see the watch library |
| `automatic` | no | `true` marks a measurement by a sensor instead of a manual entry |

**Tasker:** action *System → Send Intent*, Action and Package as above, Target *Broadcast Receiver*, extras one per field, for example `key:YOUR_KEY`, `type:hydration`, `value:250`. **MacroDroid:** action *Send Intent* with the same values. **Home Assistant:** the Android companion app can send broadcast intents with the notification command `command_broadcast_intent`.

Test from a computer:

```bash
adb shell am broadcast -a de.gessm.healthbridge.ADD -p de.gessm.healthbridge \
  --es key YOUR_KEY --es type hydration --es value 250
```

Entries appear in Health Bridge under *Recent entries*. If one is not accepted, the reason is shown there.

## Add it to your watchapp

**1.** Copy [`watch/health_bridge.h`](watch/health_bridge.h) and [`watch/health_bridge.c`](watch/health_bridge.c) into `src/c/`.

**2.** Name the bridge in the `pebble` section of `package.json`:

```json
"companionApp": {
  "android": {
    "url": "https://github.com/semagess/pebble-health-bridge/releases",
    "required": false,
    "apps": [{ "package": "de.gessm.healthbridge" }]
  }
}
```

`"required": false` matters: without it, the Pebble app shows an error to everyone who has not installed the bridge.

**Build with the Pebble SDK, not with CloudPebble.** As of December 2026, CloudPebble drops `companionApp` when it imports a project, and nothing would ever reach the bridge. `pebble build` keeps it. To check a finished app, unzip the `.pbw` and look for `companionApp` in `appinfo.json`. AquaCave builds on GitHub Actions, see its [workflow](https://github.com/semagess/Pebble_AquaCave/blob/main/.github/workflows/build.yml).

**3.** Log data:

```c
#include "health_bridge.h"

#define PERSIST_KEY_HEALTH_BRIDGE 110   // any key your app does not use

static void init(void) {
  health_bridge_init(PERSIST_KEY_HEALTH_BRIDGE);
  // ...
}

health_bridge_add(HB_HYDRATION, 250);        // drank 250 ml
health_bridge_subtract(HB_HYDRATION, 50);    // 50 ml less after all

health_bridge_log(&(HealthBridgeEntry){      // 30 minutes of exercise that end now
  .type = HB_EXERCISE, .value = 79 /* EXERCISE_TYPE_WALKING */, .duration_s = 30 * 60 });
```

If people press a button several times for one drink, add the presses up and log the total once. Otherwise every press becomes its own record. AquaCave sends one record per minute, like its own history.

No permission, message key or JavaScript is needed, and PebbleKit JS keeps working next to it. A watchapp can name only one companion that receives data, the first one in `apps` that is installed.

Watchapps without C code can send the same data in an AppMessage. See [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Supported types

The unit is part of the type. The last column follows [Google's list](https://support.google.com/googlehealth/answer/14506680) of what Google Health reads from Health Connect (December 2026).

| Constant | Unit | Read by Google Health |
|---|---|---|
| `HB_HYDRATION` | ml | yes |
| `HB_CAFFEINE` | mg | nutrition yes, caffeine not mentioned |
| `HB_ENERGY_INTAKE` | kcal | yes |
| `HB_WEIGHT` | g | yes |
| `HB_HEIGHT` | mm | not listed |
| `HB_BODY_FAT` | 0.01 % | yes |
| `HB_BODY_TEMPERATURE` | 0.01 °C | yes |
| `HB_BLOOD_GLUCOSE` | 0.01 mmol/l | yes |
| `HB_BLOOD_PRESSURE` | mmHg, two values | not listed |
| `HB_HEART_RATE` | bpm | yes |
| `HB_RESTING_HEART_RATE` | bpm | yes |
| `HB_HRV_RMSSD` | 0.01 ms | yes |
| `HB_OXYGEN_SATURATION` | 0.01 % | yes |
| `HB_RESPIRATORY_RATE` | 0.01 breaths/min | yes |
| `HB_VO2_MAX` | 0.01 ml/(kg·min) | yes |
| `HB_STEPS` | count | yes |
| `HB_DISTANCE` | m | yes |
| `HB_FLOORS` | count | yes |
| `HB_ELEVATION_GAINED` | m | not listed |
| `HB_ACTIVE_CALORIES` | kcal | yes |
| `HB_TOTAL_CALORIES` | kcal | yes |
| `HB_WHEELCHAIR_PUSHES` | count | not listed |
| `HB_SLEEP` | duration | yes |
| `HB_EXERCISE` | Health Connect exercise type and duration | yes |

## Build

```bash
./gradlew testDebugUnitTest assembleRelease
cc -std=c11 -Iwatch/test -Iwatch watch/test/test_health_bridge.c -o /tmp/t && /tmp/t
```

The end-to-end test sends data through a simulated Pebble app and reads it back from Health Connect. It needs an emulator without the real Pebble app: install `:simulator` and run `EndToEndTest`, see [`.github/emulator-test.sh`](.github/emulator-test.sh).

Every push runs all tests and also builds an APK, found under **Actions** → run → **Artifacts**.

### Publish a release

Android only installs an update if it is signed with the same key. Create one key, keep a backup, and never commit it:

```bash
keytool -genkeypair -v -keystore release.jks -alias bridge -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.jks
```

Add these repository secrets under **Settings** → **Secrets and variables** → **Actions**: `SIGNING_KEYSTORE_BASE64` (the output above), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (`bridge`) and `SIGNING_KEY_PASSWORD`. Then raise `versionCode` and `versionName` in `app/build.gradle.kts` and push a tag such as `v1.0.0`, or create the release with that tag on GitHub. The APK is attached to the release a few minutes later. Builds without the secrets are signed with a throwaway key and have to be uninstalled before the next one.

## License

[MIT](LICENSE). Not affiliated with Core Devices, Rebble or Google.
