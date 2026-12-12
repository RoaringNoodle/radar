# Radar

A dark, radar-style Android app that shows the invisible signals around you: Bluetooth devices, Wi-Fi networks, gadgets on your home network, mobile masts, GPS satellites and NFC tags.

## Install on your phone

1. On your Android phone, open **[Releases → latest](https://github.com/RoaringNoodle/radar/releases/tag/latest)**.
2. Download `radar.apk` and open it. If Android asks, allow installs from your browser.
3. Open Radar and allow **Nearby devices** and **Location**.

Every push to `main` rebuilds the APK automatically (see the **Actions** tab). New builds install over old ones.

## What it shows

| Layer | Colour | What you see | How often |
|---|---|---|---|
| **Bluetooth** | cyan | Headphones, watches, phones, TVs, beacons. Names, makers, device type, and **AirTag / Tile / SmartTag / Find Hub trackers** flagged in red | Live (many times a second) |
| **Wi-Fi** | green | Routers and hotspots: name, band, channel, security, Wi-Fi standard. Your connected network is ringed | About every 30 s (Android limit) |
| **Network** | amber | Devices on *your* Wi-Fi: Chromecasts, AirPlay, Sonos, printers, smart TVs, your router (mDNS + UPnP) | Every 45 s |
| **Cell** | pink | The mast you're connected to and neighbouring masts, with operator and signal | Every 8 s |
| **NFC** | white | Tap a tag or card on the back of the phone to see what it is (it never reads bank card contents) | On tap |
| **Sky** | violet | GPS, Galileo, GLONASS and BeiDou satellites in their **real positions**, turning with the compass | Live |

### Reading the radar

- **Distance from the centre** is an estimate from signal strength (rings at 1, 3, 10 and 30 m). Walls and bodies make things look further away.
- **The angle is not a real direction.** A phone can't tell which way a signal comes from, so each layer gets its own slice of the circle (BT, WIFI, NET, CELL) and each device a fixed spot inside it.
- **The Sky tab** is the exception: satellite directions are real.
- Blips glow as the sweep passes and fade when a device goes quiet.

### Hunt mode

Tap any Bluetooth or Wi-Fi device, then **HUNT**. The screen becomes a Geiger counter: it beeps faster and glows hotter as the signal gets stronger. Walk slowly and turn on the spot, because your body blocks signal.

## Project layout

```
app/src/main/java/com/roaringnoodle/radar/
├── MainActivity.kt          NFC reader mode, lifecycle
├── RadarViewModel.kt        starts/stops scanners, builds UI state
├── Permissions.kt
├── model/                   Signal, Satellite, distance estimates
├── scan/
│   ├── BleScanner.kt        Bluetooth LE scan
│   ├── BleDecoder.kt        manufacturer IDs, Apple Continuity, tracker detection
│   ├── WifiScanner.kt       Wi-Fi access points
│   ├── NetworkScanner.kt    mDNS / DNS-SD and SSDP / UPnP discovery
│   ├── CellScanner.kt       LTE / 5G / 3G / 2G masts
│   ├── GnssScanner.kt       satellites
│   ├── Compass.kt
│   └── NfcInspector.kt
└── ui/                      Compose UI: radar, sky, list, detail sheet, hunt mode
```

Built with Kotlin and Jetpack Compose. Minimum Android 8.0, targets Android 16.

## Build it yourself

Open the folder in Android Studio and press Run, or:

```
./gradlew assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`.

> **Signing:** builds are signed with the shared development key in `app/debug.keystore` so updates install over each other. It's public, so make your own private key before publishing to the Play Store.

## Ideas for next

- "Following you" alerts: warn when the same unknown tracker appears at several places
- Wi-Fi RTT / Bluetooth Channel Sounding for accurate distance on supported phones
- Classic Bluetooth discovery (older speakers and car kits)
- Router brand lookup from MAC prefixes
- History timeline of what was around you
- Home-screen widget
