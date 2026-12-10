# Changelog

## Melo 1.5.0

### Melo Together

- Listen in sync with friends in a shared room, with a QR code to join in person.
- Rooms survive a server restart: the host's app makes the room again under the same code and listeners rejoin on their own.
- Invite links open Melo directly. The join prompt shows the room's name, its song and who is in it.
- The host can make a listener the host, or hand the room over and leave. Rooms hold 2 to 10 people.
- Up next says who added each song, and joins, leaves and host changes show as messages. Listeners see skip, seek, shuffle and repeat dimmed.

### Muzo add-on

- Muzo is built in: enter your Muzo Data API key and Melo builds the add-on address itself. It is asked for search, Direct Source Stream, lossless upgrades and downloads.
- While a key is saved, the YouTube ids of tracks that play are shared with Muzo so it can add what it lacks. Only ids; no key, account, titles or times.
- When YouTube refuses a track (the bot check, a block), Melo asks every add-on and JioSaavn before skipping, and switches in seconds.

### Tablets, foldables and wide screens

- Pages, Speed Dial and the player adapt to the window. On wide screens the player stays open beside the pages, with keyboard and mouse support and a smoother side player.

### Library

- Sort and filter sheet with a custom order, and a filter by source: Spotify, YouTube Music or on this device.
- Select songs, then add them to a playlist, queue, download, hide, unlike or remove their download in one go.
- Refresh Spotify, YouTube Music or both, rescan the device, and make a playlist from a folder. Library settings has its own page.
- A Downloaded songs page: artwork, title, artist, size, format and bitrate, sorted by date, title, size or quality.
- Backups now carry playlist covers, YouTube Music likes and followed artists, add-ons, listening history and audiobook progress.
- Follow YouTube Music artists; they appear in your library.
- Import a device folder as a playlist.

### Playback and player

- The AutoMix overview sits above the queue.
- The landscape player shows the current lyric line, and lyrics translate automatically.
- The Discord card shows the song, its quality and the playback speed.
- Download lossless from add-ons without Direct Source Stream; downloaded tracks are labelled.

### Design

- Held cards and rows lift into a blurred menu across Home, Library, Search and more.
- A new pull-to-refresh indicator, a fully opaque solid navbar, and a Home title that follows the page as you swipe.
- Artist pages list every song, and the artist picker shows each artist's picture.

### Android and integrations

- Melo shows up in Samsung Routines' "Play music" targets.
- Android Auto: a Shuffle Play row at the top of opened playlists.
- An island build for ColorOS and OriginOS phones, installed as `com.netease.cloudmusic` so the system's media capsule shows Melo. It is a separate app from regular Melo, cannot be installed on a phone that has NetEase Cloud Music, and updates only from `Melo-Island-v1.5.0.apk`.

### Fixes

- Skips are faster: the next deck is warmed up before you skip, and the launch splash opens as soon as the first frame is ready.
- The Discord card stays in step with pauses.
- The mini player no longer flickers when it docks beside the nav bar, and the full player's quality caption keeps its height on skip.
- Crashes and memory issues from 1.4.1: a native abort in Smart Transitions, the media button hitting the service timeout, an unmounted storage volume, large playlist CSVs, downloads and the Discord gateway.
- Android Auto shows the last track instead of "tap to open", opens playlists as track lists, and queues Spotify likes made while the phone UI is closed.
- Spotify imports keep their cover art, and Liked Songs survive a Spotify metadata failure.
- Artist and album come from a track's own tags when they are richer ([#34](https://github.com/aarush-io/melo/issues/34)).
- Tapping the open Search tab puts the cursor in the field ([#29](https://github.com/aarush-io/melo/issues/29)).
- Collection pages show the whole cover, not a cropped band ([#25](https://github.com/aarush-io/melo/issues/25)).
- Search starts at the top after a new search; the Device source tab is gone.
- Canvas clips no longer burn mobile data ([#37](https://github.com/aarush-io/melo/issues/37)): they load only when shown playing, are capped to the screen size and replay from a disk cache.
- Home and list images are decoded at the size shown, so scrolling is smoother.

## Melo 1.4.1

### Fixes

- Sign-in, Home and search work again in countries YouTube Music does not list, on a SIM from one of them or through a VPN. Melo now sends YouTube a country and a language it accepts, instead of one it answers every request for with an error.
- Songs that would not play since 1.3 play again ([#22](https://github.com/aarush-io/melo/issues/22)): when a phone's audio decoder fails mid-track, as some Samsung ones do, Melo moves to Android's own decoder and keeps playing.
- A song whose YouTube Music search failed on a bad connection is tried again later, instead of being skipped as not found.
- A crash when saving or reading a large library ([#23](https://github.com/aarush-io/melo/issues/23)).
- A track that cannot be played is skipped with the reason: a copyright claim (with the claimant when YouTube names one), not available in your country, age-restricted, private, needs Premium, paid content, removed or not found.
- The bitrate shown for lossless add-on tracks is measured from the add-on's own file.
- Speed Dial is no longer clipped under the top bar when no category chips sit above it.

### Smoother scrolling

- Moving between Speed Dial and the artist dial, and scrolling back to the top, no longer drops frames as the tab bar and mini player fold and unfold.
- Lighter glass behind the pages, as in 1.3.1.
- The background blobs update less often, hold still while you touch the screen, and pause while the full player is open.

### Crash reports

- Melo sends crash reports to Firebase Crashlytics so crashes can be found and fixed, along with a few handled failures such as a track YouTube refuses to play or a request it rejects. A report holds the error, the device model, and the Android and app versions; never account details, track names, artists or searches.
- On by default. Settings → Privacy → Send crash reports turns it off and deletes any report not yet sent. A backup does not carry this choice. See the [privacy policy](PRIVACY.md).

### Under the hood

- Firebase BoM 35.2.0.
- YouTube client keys moved into a file of their own.

## Melo 1.4.0

### Playback

- AutoMix: transitions timed and blended from each track's beats and vocals. Its models download the first time it is turned on.
- Crossfade with a chosen length.
- Bit-perfect output to USB DACs, at each track's own sample rate.
- JioSaavn search and streams, as an option beside add-ons.
- More YouTube stream sources, tried in turn when one fails.
- Lossless downloads: with Direct Source Stream on, a download keeps an add-on's file when an add-on that allows downloads holds the track. Settings marks add-ons that keep to playback.
- An [add-on developer guide](docs/ADDONS.md) for anyone writing an add-on.

### Listening

- LibriVox audiobooks that remember where you stopped.
- Lyrics translation and transliteration.
- Scrobbling to Last.fm, Libre.fm, ListenBrainz and sonosphere.fm.

### App

- German, Spanish, Italian and Brazilian Portuguese, beside English and French.
- Android Auto and home-screen widgets.
- Customize For You: choose which Home sections show and drag them into your order. Settings → Home keeps the look: gradients, collage patterns and the reset.
- Switch between Google accounts.
- The mini player can fold into the tab bar as you scroll.
- Add the playing song to a playlist straight from the full player.
- Separate download quality for Wi-Fi and mobile data.
- The lyrics search dialog uses the Glass style.

### Fixes

- A crash when some sheets opened before they had been measured.
- A request that timed out on a connection the network had dropped is retried once on a fresh one, instead of failing.
- The bitrate shown for YouTube streams is the stream's average, not its peak.
- Song rows without an artist no longer start with a stray separator.
- The sort sheet shows the direction card only for sorts that can be flipped.
- Lyrics search: “Found 1 match” in proper singular and plural, and no stray dot when a result has no album.

## Melo 1.3.1

- In the Glass style, the tab bar's selection pill looks like glass all the way between tabs.
- Lossless follows you between Wi-Fi and mobile data mid-track, and reconnects before falling back.
- When one YouTube source cannot play a song, Melo tries the next one instead of skipping it.
- Redesigned update prompt and community invite.
- Live listener count: while Melo is open or playing, it sends a random ID to its server for the public count of listeners.
- The Google and Discord sign-in pages no longer flicker.

## Melo 1.3.0

- A new M logo on the splash screen, notification icon, lyrics share card and headers.
- The Discord status you choose is kept, including while music is paused.
- Quality settings in their own section, with separate choices for Wi-Fi and mobile data.
- Separate APKs for 64-bit and 32-bit ARM phones, beside the universal one.
- The welcome tour replay was removed from Settings.

## Melo 1.2.3

### Fixes

- Fixed a crash when playing a song while you have local playlists saved.

## Melo 1.2.0

### Home

- Speed Dials refresh more smoothly, with improved Lucky and History tiles.
- The Mixes dial can show Spotify playlists when your account is connected.

### Playback

- Play a song on its own and radio recommendations will follow.

### Player

- Track titles and artist names stay visible more reliably.

### Settings

- Account options and settings are easier to find.

## Melo 1.0.0 — Public launch

- Release Melo as a standalone Android app with the in.melo application ID.
- Publish the complete application source and signed ARM64 APK.
- Connect in-app update checks to Melo's public GitHub Releases feed.
- Bring the dot-matrix identity, monochrome interface, colourful artwork, and refined start page together in one release.
