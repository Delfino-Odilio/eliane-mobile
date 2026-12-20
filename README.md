<p align="center">
  <img src="docs/readme/banner.webp" width="100%" alt="eliane, OpenCode on your phone and computer">
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/Delfino-Odilio/eliane-mobile?include_prereleases&style=flat-square&label=release&labelColor=141413&color=4a7dfb" alt="Latest release"></a>
  <a href="../../releases"><img src="https://img.shields.io/github/downloads/Delfino-Odilio/eliane-mobile/total?style=flat-square&label=downloads&labelColor=141413&color=3fb98b" alt="Downloads"></a>
  <a href="../../stargazers"><img src="https://img.shields.io/github/stars/Delfino-Odilio/eliane-mobile?style=flat-square&label=stars&labelColor=141413&color=e0a33a" alt="Stars"></a>
  <img src="https://img.shields.io/badge/Android-8%2B-F0EEE6?style=flat-square&labelColor=141413" alt="Android 8+">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Delfino-Odilio/eliane-mobile?style=flat-square&labelColor=141413&color=F0EEE6" alt="MIT license"></a>
</p>

<p align="center">
  <a href="../../releases/latest"><b>Download</b></a>
  &nbsp;&nbsp;&nbsp;
  <a href="https://almost-apps.vercel.app/en/download/eliane"><b>Website</b></a>
  &nbsp;&nbsp;&nbsp;
  <a href="https://almost-apps.vercel.app/en"><b>almost</b></a>
  &nbsp;&nbsp;&nbsp;
  <a href="https://github.com/mistqkw/eliane-desktop"><b>Computer version</b></a>
  &nbsp;&nbsp;&nbsp;
  <a href="../../issues/new"><b>Report a bug</b></a>
</p>

eliane runs a full OpenCode server on your Android phone. It unpacks Ubuntu 24.04 in proot (no root), starts `opencode serve` on the phone and gives it an app built for a touch screen. The agent writes and runs code, builds sites you can open right away, answers with charts and pictures, and can act on the phone itself. You don't need a computer, but you can connect to OpenCode on one too.

<p align="center">
  <a href="https://almost-apps.vercel.app/video/eliane-film.mp4">
    <img src="docs/readme/film.webp" width="100%" alt="The eliane film: a sketch comes to life, then the app's features over a painted sky">
  </a>
  <br>
  <sub><a href="https://almost-apps.vercel.app/video/eliane-film.mp4">Watch the film with sound</a></sub>
</p>

<p align="center">
  <img src="docs/readme/home.webp" width="24%" alt="Home with the cloud">
  <img src="docs/readme/chat-plot.webp" width="24%" alt="A reply with a graph">
  <img src="docs/readme/usage.webp" width="24%" alt="Usage and context">
  <img src="docs/readme/providers.webp" width="24%" alt="Providers">
</p>
<p align="center">
  <img src="docs/readme/settings.webp" width="24%" alt="Settings">
  <img src="docs/readme/reflect.webp" width="24%" alt="Reflect">
  <img src="docs/readme/devices.webp" width="24%" alt="Remote devices">
</p>

## Download

The project's site: [almost-apps.vercel.app/en/download/eliane](https://almost-apps.vercel.app/en/download/eliane). eliane is made by [almost](https://almost-apps.vercel.app/en), a small family of apps.

| Where | What you get | File |
|---|---|---|
| Android 8+, arm64 | The full app with its own OpenCode server on the phone | `eliane-mobile-<version>.apk` |
| Android, 32-bit (armv7) | Connects to OpenCode on a computer, no server on the phone | `eliane-mobile-<version>-armv7.apk.zip` |
| Windows, macOS, Linux | [eliane desktop](https://github.com/mistqkw/eliane-desktop/releases), the same app for the computer | `.msi`, `.dmg`, `.tar.gz` |

1. Download the APK from [Releases](../../releases/latest) and install it. Android asks to allow installs from this source.
2. On first launch the app downloads Ubuntu Base and OpenCode, so it needs internet and some free space.
3. Pick a model and start a chat. Later updates arrive inside the app.

## What it can do

**Chat like in Claude.** Replies type out smoothly, long ones split into cards at each heading (switch it in the chat's menu), and the agent's steps fold into one line you can open. When the agent asks something, a card pops up with numbered answers, your own answer by text or voice, and Skip.

**Charts and pictures.** Ask for a graph of your numbers or a drawing: line, bar and pie charts, math plots and SVG pictures are drawn right in the reply, with a small animation while they're being written.

**Artifacts.** Files the agent writes collect in one place. Pages and pictures run as soon as you open them; the code, full screen, the browser, Share and Downloads are in the menu. Sites the agent builds open in a live preview that reloads on every edit.

**A team of agents.** Helpers with their own name, role and model work in parallel as OpenCode subagents, and the chat shows what each one is doing. Or let the main agent decide how many it needs.

**Review what changed.** Every command, diff and thought is one tap away, command output shows while it runs, and after a task you keep or undo each edited file.

**Skills and commands.** Type `/` to pick a skill. Skills are ordinary `SKILL.md` folders, so the ones from Claude or ChatGPT import as they are, and the agent can write new ones.

**GitHub.** Sign in once with a device code. The agent can clone, commit, push and open pull requests as you, with your name and noreply email and no AI attribution.

**Phone tools.** Notifications, reminders, alarms, clipboard, camera, location, Downloads and Share, through an MCP server the app gives the agent. Each tool can be turned off.

**Any model.** OpenCode Zen and Go, the free models, GitHub Copilot, a key for any provider OpenCode supports, or your own server: Ollama, vLLM, LM Studio or anything that speaks the OpenAI or Anthropic API.

**Usage at a glance.** The 5-hour, weekly and monthly limits, and what fills the context window, from one ring in the top bar.

**Long tasks.** If Android stops the server in the middle of a task, the chat offers to continue, or the task continues by itself when the server is back. Progress can show on the lock screen with Allow and Deny right there.

**Your computer.** Scan a QR code to connect to OpenCode on your computer; chats and memory move between the phone and the computer on the same network.

**Memory.** The agent keeps what it learns about you in markdown files, sorted by topic, and you see and edit all of it.

**The cloud.** A small pixel cloud lives in the app: it acts out what the agent is doing, reacts to taps and petting, dresses up for holidays and has its own room with games. The new look is calm and paper-colored in light and dark; the old night sky with pixel clouds is still in Settings, along with other looks.

**Languages.** English, Russian and Brazilian Portuguese.

## How it works

- `runtime/` downloads and unpacks the rootfs and OpenCode and runs them through proot (from Termux, shipped as `libproot.so` in `jniLibs`). `ServerService` is a foreground service that keeps the server alive.
- `api/` is a REST and SSE client for OpenCode 1.x.
- `data/` holds chat state, the model catalog, usage, memory, skills, GitHub sign-in, the phone MCP server (`PhoneBridge`), translations, backup and updates.
- `ui/` is the Compose app. Looks live in `ui/theme/Looks.kt`, the chart and picture blocks in `ui/components/RichBlocks.kt`.
- `tools/connect-qr.sh` starts OpenCode on a computer and prints the QR code for the app.
- `tools/promo/` has the scripts for the promo videos and banners.

OpenCode is pinned to 1.19.4 (`RuntimeController.OC_VERSION`), the version the app is tested against.

`targetSdk` is 28 on purpose: from 29 on, Android doesn't allow running binaries from the app's data folder, and proot needs that (Termux does the same). That is also why the app ships as an APK and not through Google Play.

## Build

```
./gradlew :app:assembleDebug
```

JDK 21 is required. Release builds are made by GitHub Actions when a `v*` tag is pushed (`.github/workflows/release.yml`).

## Contributing

Bugs and ideas go to [Issues](../../issues). Translations live in `app/src/main/assets/i18n/` as plain tab-separated files, one per language, so fixing a line is a small pull request.

This is a beta and there are bugs. It's mostly tested on a Pixel; reports from other phones help a lot.

## License

The app's own code is MIT (see `LICENSE`).

eliane is an unofficial client and is not affiliated with the OpenCode developers. "OpenCode" is the name of their project (MIT). The app includes proot and libtalloc from Termux (GPL-2.0 / LGPL-3.0), whose sources are in the Termux project, and downloads Ubuntu Base 24.04 and OpenCode on first launch; those keep their own licenses. Provider icons come from [@lobehub/icons](https://github.com/lobehub/lobe-icons) (MIT); the logos belong to their owners. Fonts: Inter, Source Serif 4, Red Hat Display and JetBrains Mono, all SIL OFL 1.1.

<p align="center"><sub>made by <a href="https://almost-apps.vercel.app/en">almost</a></sub></p>
