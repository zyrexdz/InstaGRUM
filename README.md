# InstaGRUM

An offline creator simulator for Android. Post a photo from your phone, watch a fictional audience react, then go Live and see who comes back. No login is required. The live simulator works offline. The only online features are optional: the AI audience you enable manually during a Live, and the device speech service when it is not on-device.

**Already using GitHub v1.1?** Keep it installed. Version 1.4 and newer use a different signing key and cannot update v1.1 in place. Uninstalling erases local data.

[**Download InstaGRUM v1.8.2 APK**](https://github.com/zyrexdz/InstaGRUM/releases/download/v1.8.2/instagrum.apk) · [Release notes](https://github.com/zyrexdz/InstaGRUM/releases) · [Build from source](#build-from-source)

[![InstaGRUM 1.2: a photographer’s profile grid, a Live session with chat and floating hearts, and the For you feed](docs/v1.2/creator.png)](docs/v1.2/creator.png)

**Profile · Live · For you** — Native Android screenshots from **InstaGRUM 1.2** with a simulated account. Tap any image to open it full size.

## From camera roll to first reactions

Choose a single photo or video with **Select**, or tap **Allow gallery access** to browse recent media. Add a caption, location or poll, then share to your simulated audience. Choose **Post only to profile** to keep a post out of recommendations.

[![Gallery with device access controls, the New post editor with a pinned Share button, and Activity filtered by interaction type](docs/v1.2/publish.png)](docs/v1.2/publish.png)

The first viewers influence who sees the post next. Early likes and comments can extend its reach beyond your followers. Switch from Quiet to Celebrity to change the pace, or open **Professional dashboard** to compare posts. The numbers describe your simulation, not a prediction about a real account.

## Your regulars, on and off Live

Start a Live with a three-second countdown. Cancel or press Back before it reaches zero to stay in the editor. During a session you can pin a comment, answer questions or run a poll. The recap shows peak viewers, likes and comments from that session.

[![Messages inbox with fictional creators, the Live recap with session totals, and the light theme profile](docs/v1.2/community.png)](docs/v1.2/community.png)

Returning fans can reference earlier posts. By default, messages, replies and Live chat come from local rules and templates. The app can use caption topics, but it does not analyze your photos or contact real people.

## Optional AI audience

The app includes the AI audience. It stays off until you turn it on during a Live, and normal simulation makes no network requests. Build it like the rest of the app with `./gradlew assembleDebug`.

During Live, tap the sparkle icon or **Live options → AI audience**. Choose Claude, OpenAI or a trusted custom HTTPS endpoint implementing OpenAI Chat Completions (full URL, model, optional bearer key). Enter settings and tap **Turn on AI**. Changes are saved automatically, encrypted with Android Keystore, and restored after closing the app. Saved settings are excluded from backups; **Forget saved settings** removes them. AI stays off in each new Live until you turn it on. Tap the status or sparkle to turn it off. Muting, leaving the foreground or pausing simulation suspends listening.

While AI is on, normal template-generated viewer chat is disabled and old non-host comments are cleared on activation: only AI replies appear. Comments react to specific words from what you say, use distinct casual viewer voices, avoid repeating recent lines and are paced like live chat. If you are quiet and no vision model is configured, no viewer comments are generated.

**Busy-room bursts:** each spoken phrase scales with the room. A 40,000-viewer Live generates about 222 comments from one phrase (capped at 300). Generation is split into parallel batches of up to 50 lines and delivered as one burst so it does not crawl. Silent vision bursts are capped at 80. Slower reasoning models and very large bursts use more tokens.

**Vision model (optional):** enter a vision-capable model ID from the same provider in **Vision model (optional)**. It uses the same endpoint and API key as the main model. After about 12 seconds of silence with viewers present and the camera on, the app captures a downscaled camera frame, sends it to the vision model for a short scene description, and gives that description to the main model so viewers can comment on what they see. While you remain quiet it checks again about every 30 seconds (18 seconds with Save tokens off) and only generates new comments when the description changes. Vision errors are shown without stopping voice comments. A Live cover image or camera off has no vision capture.

Android uses its system English (US) speech service, on device where available; otherwise that service may process audio online. Short transcript excerpts and optional camera frames go to your chosen provider, which may charge you. Transcripts and frames are not saved separately, but generated comments may repeat speech and are stored in local chat and backups. Only fictional viewers respond. Speech is processed by phrase, not word-by-word, and accuracy and latency depend on the device and service.

Spoken phrases trigger immediately with only a 120ms merge delay; there is no long request throttle. Parallel model chunks stream into chat as continuous paced bursts (up to 300 comments) instead of one dump. Save tokens now only controls how often the optional vision model checks the camera (every 30 seconds, or 18 seconds with it off). The app does not request reactions during silence or without eligible viewers.

## AI post engagement and live growth cues

Normal feed posts and reels (not stories) are scored by your saved AI chat model when you share them. The AI reads the caption, location and format, estimates importance/popularity, sets likes, comments and views within bounds based on your follower count, writes the first realistic viewer comments, and raises the post viral potential. Posts scored 78+ automatically start a temporary simulated viral wave unless profile-only. If AI is not configured or fails, the post still publishes normally.

Live sessions also react to the title and spoken announcements. Giveaway, giveaway-prize, live-link/platform, event, collab and milestone cues create a temporary audience boost scaled by your follower count. Boosts fade over roughly 2.5-3.5 minutes, do not stack infinitely, and the active boost label appears under the Live header. This needs the AI audience microphone for spoken cues; title cues apply on their own.

## Live readiness, raids and viral cooldown

Live cues now include **Raid** when you mention another creator sharing your live; it creates a short incoming-viewer wave. AI-scored viral waves have a 4-hour account cooldown, so consecutive posts cannot all auto-trigger viral waves. Speech recognition now emits settled partial transcripts faster and merges extensions without duplicating words.

## Battery and background activity in v1.3

Open **Settings → Battery and background activity** to choose how profiles grow while you’re away.

- **Battery saver** catches up when you reopen a profile, without scheduled background growth.
- **Balanced** lets Android schedule checks when battery and storage allow.
- **Real-time** checks more often and keeps a notification visible. It uses more battery.

[See the new battery settings](docs/v1.3/battery.png). Individual profiles can still opt out of activity while away.

## Accounts and backups

- Tap your username to switch between up to five local profiles. **Add account** opens a form. Back or Cancel leaves the current profile unchanged.
- Under **Settings → Backup and recovery**, **Save backup** exports JSON account data without photos or videos.
- **Save with media** creates an unencrypted ZIP containing private media and messages across accounts, up to 1 GB. Keep it private. Use **Restore ZIP** to bring the media back with the account data.

## Install or update

InstaGRUM runs on Android 8.0 or later. The v1.8.2 APK has the same package name and signing certificate as GitHub v1.2 through v1.8.1. Open it over an existing v1.2 or newer installation and choose **Update**.

**Keep your installed copy.** Android requires a matching app ID and signing certificate for an in-place update. A locally built APK may use a different key. If Android rejects an update, do not uninstall or clear storage. Back up your accounts and keep independent copies of your original photos and videos.

## Build from source

Use JDK 21 and Android SDK Platform 35. Set `ANDROID_HOME` to the SDK directory or put `sdk.dir` in a local `local.properties` file. On Windows use forward slashes in that path and replace `./gradlew` with `gradlew.bat`.

Clone the repository and run these commands from the project root:

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew assembleRelease
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Without a configured release keystore, even `assembleRelease` uses debug signing. The v1.8.2 APK is a minified release build using this checkout’s debug signing certificate. It does not match the [v1.1 APK](https://github.com/zyrexdz/InstaGRUM/releases/tag/v1.1).

The app uses Kotlin, Jetpack Compose, CameraX and Media3. The screenshot tests exercise the UI with sample media and write native captures to `app/build/studio/`.

[View screenshot tests](app/src/test/java/com/instagrum/local/ui/StudioTest.kt) · [View CI runs](https://github.com/zyrexdz/InstaGRUM/actions/workflows/ci.yml)

## License

[MIT license](LICENSE) · [zyrexdz](https://github.com/zyrexdz)

InstaGRUM is independent of Instagram and Meta. Nothing you post in the simulation is published to Instagram.
