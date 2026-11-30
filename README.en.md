<h1 align="center">Quiet TV</h1>

<p align="center"><strong>An open-source Android TV launcher you can control with your remote and configure from your phone.</strong></p>

<p align="center">
  <a href="README.md">简体中文</a>　|　<a href="https://beatsad.github.io/quiet-tv/">Download APK</a>　|　<a href="#install-and-try-it">Install guide</a>　|　<a href="docs/USAGE.en.md">User guide</a>
</p>

<p align="center"><img src="docs/assets/cover.png" alt="Quiet TV on a television alongside its phone settings page" width="100%"></p>

Keep favorite apps, folders, and inputs within easy reach. Set your own wallpaper and turn the idle screen into a flip clock, a photo wall, or a gallery of posters from your home library. The launcher has no built-in ads and everyday use requires no Quiet TV account.

## Install and try it

| Method | How to start |
| --- | --- |
| **Use the AI Skill** | Install the [desktop setup Skill](skills/quiet-tv-switch/SKILL.md) in a desktop AI tool with Skill and terminal support, then ask it to install or configure Quiet TV on your television. |
| **Copy the AI prompt** | Open the [installation page](https://beatsad.github.io/quiet-tv/), copy the prompt, and hand it to a desktop AI tool. The [Agent guide](docs/AGENT.md) covers installation, upgrades, troubleshooting, and recovery. |
| **Install the APK manually** | Choose an APK from the [installation page](https://beatsad.github.io/quiet-tv/) or [GitHub Releases](https://github.com/BeatsAD/quiet-tv/releases) and follow the [install guide](docs/INSTALL.en.md). Choose Standard for Android 5.0+ or Compatibility for Android 4.0–4.4. Check the [in-place upgrade requirements](docs/INSTALL.en.md#in-place-upgrade-and-recovery) for an existing installation. |

## Features

| Feature | What you can do |
| --- | --- |
| **Remote-friendly Home** | Pin favorite apps to the first screen and press Down to browse all apps. Long-press to move or hide apps or add them to folders. Pick your Quick Controls and expand them on focus. Supported apps can show artwork when focused. |
| **Desktop customization** | Switch between Classic and Art Gallery. Show or hide the clock, date, weather, greeting, and shortcut buttons independently and preview changes live. Pick icons from the library or upload your own. |
| **Wallpapers and screensavers** | Use daily wallpapers, your own photos, or video. Choose a separate flip clock, photo wall, or Movie Wall screensaver. Sync posters from Feiniu Media, Jellyfin, Emby, Plex, or a NAS share and view them offline. |
| **Phone settings** | Scan the QR code and pair in a browser on the same local network. Reorder apps by dragging, manage folders, upload and crop artwork, configure backgrounds, and send Chinese text to the TV. Bookmark the page after pairing. |
| **Inputs and startup** | Switch inputs temporarily or use Watch TV to open your saved input. Start an app after boot, with an optional wait for network connectivity or a delay. |
| **Child Mode** | Hide or lock individual apps and set one-time or recurring time limits. Show a break screen when time runs out, or start a parent verification quiz from a phone. |
| **Files and maintenance** | Transfer files between the TV and phone, browse TV storage and USB drives, preview files, and install APKs. Manage app categories, back up and restore the desktop, and check for and verify in-app updates. |

Dynamic weather wallpapers download their assets separately. The optional Tailscale core targets ARM64 televisions and phones running Android 8 or later. Check the component release status before use. Boot ad troubleshooting and system app management depend on the model, firmware, and permissions. See [optional components](docs/OPTIONAL_COMPONENTS.md), [app management](docs/APP_MANAGEMENT.md), and [in-app updates](docs/UPDATES.md).

## Screenshots

<table>
  <tr>
    <td width="50%" valign="top">
      <p><strong>Favorites, time, and weather</strong></p>
      <img src="docs/assets/home.png" alt="Quiet TV Home with favorite apps, time, weather, and Quick Controls" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>Movie Wall screensaver preview</strong></p>
      <img src="docs/assets/media-wall.png" alt="Quiet TV Movie Wall preview using a demo poster library" width="100%">
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <p><strong>Desktop layout and live preview</strong></p>
      <img src="docs/assets/desktop-settings.png" alt="Quiet TV display settings and a live preview of Home" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>Flip clock screensaver</strong></p>
      <img src="docs/assets/wallpaper-screensaver.png" alt="Quiet TV screensaver controls and flip clock preview on the television" width="100%">
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <p><strong>Wallpaper settings from your phone</strong></p>
      <img src="docs/assets/phone-web.png" alt="TV wallpaper settings alongside the synced wallpaper page in a paired phone browser" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>Default input grid</strong></p>
      <img src="docs/assets/app-and-input.png" alt="Quiet TV grid of HDMI inputs that can be saved as the default" width="100%">
    </td>
  </tr>
</table>

[Capture versions and image provenance](docs/assets/README.md)

## Supported devices and validation

Use the minimum Android version to select an APK. Desktop takeover, the physical HOME button, startup, and input switching depend on the television's firmware and permissions. Try Quiet TV first and keep a way to [restore the original launcher](docs/SETUP.md).

| Device or platform | Recorded result |
| --- | --- |
| Sony BRAVIA VH1, Android 12 | A maintainer checked an in-place update to a local 2.1.x test build, its default HOME configuration, and an existing app folder. |
| Coocaa / Skyworth 55G20, Android 8 | A community report confirms the physical HOME button and reboot entered Quiet TV after setup on an earlier build. |
| Mi Box 2 Enhanced, Android 4.4.2 | A community report confirms installation and ordinary use on an earlier compatibility build. |
| TCL / FFALCON | Third-party launcher installation, the physical HOME button, and inputs are checked per firmware. See the compatibility guide for current adaptation work. |

[Device records with build versions](docs/COMPATIBILITY.md#样机验证记录)　[Share a device report](https://github.com/BeatsAD/quiet-tv/issues/new?template=device_adaptation.yml)

## Documentation and contributing

- Use and troubleshoot: [User guide](docs/USAGE.en.md), [installation guide](docs/INSTALL.en.md), [setup and recovery](docs/SETUP.md), [documentation index](docs/README.md).
- Report and discuss: [Report a bug](https://github.com/BeatsAD/quiet-tv/issues/new?template=bug_report.yml), [request a feature](https://github.com/BeatsAD/quiet-tv/issues/new?template=feature_request.yml), [Discussions](https://github.com/BeatsAD/quiet-tv/discussions).

## Contribute and maintain

Contributions to Android features, remote navigation, translations, and device testing are welcome. Browse [good first issues](https://github.com/BeatsAD/quiet-tv/issues?q=is%3Aissue%20is%3Aopen%20label%3A%22good%20first%20issue%22) and follow the [contribution guide](CONTRIBUTING.md) when opening a PR.

| Path | Purpose |
| --- | --- |
| [app/](app/) | Android launcher and television features |
| [phone-web/](phone-web/) | Browser-based phone settings bundled with the TV app |
| [remote-core/](remote-core/) | Source for the optional Tailscale core |
| [skills/quiet-tv-switch/](skills/quiet-tv-switch/) | Desktop AI entry point for installation, upgrades, troubleshooting, and recovery |
| [home-proxy/](home-proxy/), [coocaa-home-shim/](coocaa-home-shim/), [xiaomi-home-helper/](xiaomi-home-helper/) | HOME relay and vendor compatibility modules |
| [scripts/](scripts/), [updates/](updates/) | Build and maintenance tools, signed update manifests |

A source build needs Git, Python 3, JDK 17 or 21, Android SDK platform 36, and build-tools 36.0.0. Set `ANDROID_HOME` or configure `sdk.dir` in `local.properties`, then run:

```sh
git clone https://github.com/BeatsAD/quiet-tv.git
cd quiet-tv
./gradlew :app:assembleDebug --console=plain
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. See the [source build guide](docs/INSTALL.en.md#fresh-clone-build) and [versioning policy](docs/VERSIONING.md).

## Credits and license

Quiet TV is based on [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv). Thank you to **Gathin** for the original project. BeatsAD maintains Quiet TV independently, with no affiliation with the upstream project or TV and app brands.

The project uses the [MIT license](LICENSE). Third-party code, fonts, icons, weather data, and media follow their respective terms. See [third-party notices](THIRD_PARTY_NOTICES.en.md).

## Let's connect

![Public contact details and QR codes for WenBin AI LAB](docs/assets/contact-16x9.png)
