# MiracleTube

MiracleTube is a Kotlin Android app for browsing channels and watching public YouTube videos. It uses Android Views, [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.3) and [Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer). No YouTube API key or Google sign-in is configured.

## Watching videos

- Tap the magnifying glass to search for videos and channels. Choose **Channels** to narrow the results. You can also paste a video or channel link or enter a channel handle such as **@AndroidDevelopers**. The Home topics use preset searches.
- Tap a creator's photo or name in the feed or below a video to open their channel. Choose **Videos**, **Shorts** or **Live** when available, then tap an upload to play it. Scroll down to load older uploads.
- Use the sliders button on Home to set the preferred maximum. The default is 1080p at 60 fps. Use the quality button below a video to select an available AVC format or return to Auto.
- Open the bar chart button during playback for a snapshot of the active video format, decoder, dropped frames and buffered time. The format's frame rate describes the stream. It does not measure frames delivered to the display.
- Tap the video to reveal controls. The phone with arrows beside Share switches between landscape fullscreen and portrait. Back returns to portrait after a manual landscape switch. The fullscreen button at the bottom right expands the player without requesting a rotation.
- The glass navigation bar samples a small strip of feed thumbnails as you scroll. Video controls use translucent surfaces and leave the video frames untouched.
- Bookmarks and the most recent 60 watched items are stored locally. History records the first rendered frame. Saved items need a connection to play.

## Playback behavior

MiracleTube matches AVC1/H.264 by codec metadata, with a limited set of known YouTube AVC format IDs when metadata is absent. It prefers hardware decoders and renders through a SurfaceView. It tries an AVC variant of the HLS playlist first, then can pair the corresponding video stream with an audio stream using Media3. It does not transcode VP9 or AV1 on the device.

For directly selectable qualities, Auto steps down after two consecutive four-second samples with at least 60 frames each and more than 8% dropped. A manual quality selection disables that automatic step for the current video. Playback errors can still trigger a source or decoder fallback. Live or HLS-only videos can have fewer controls.

Some videos require sign-in, are unavailable in a region, or have no compatible AVC stream. YouTube can change its responses. Check the [extractor releases](https://github.com/TeamNewPipe/NewPipeExtractor/releases) if previously working searches or streams stop resolving. The app offers an external YouTube link on failure.

## Build and test

Use Android Studio's bundled JDK and SDK 37. The minimum Android version is 7.0 (API 24). The debug build is signed with the local debug key.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The optional integration tests search public videos and channels, read stream metadata and check pagination on a channel. To run them in PowerShell, set the variable for that command session.

```powershell
$env:LUMA_NETWORK_TEST = "1"
.\gradlew.bat :app:testDebugUnitTest --tests "*YouTubeLiveTest" --tests "*ChannelTest" --rerun
Remove-Item Env:LUMA_NETWORK_TEST
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The project uses NewPipeExtractor under its [GPL-3.0-or-later license](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.27.3/LICENSE).
