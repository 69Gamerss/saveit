# SaveIt for Android: design

Name: SaveIt. Application id: io.github.x69gamerss.saveit. English only. For anyone who finds it on GitHub.

## Goal

Save videos from Instagram, Facebook, TikTok, Pornhub and the other sites yt-dlp supports, on Android 10 and later.
Replaces SealX. Source is public under GPL-3.0. The signing key is never in git.

Out of scope for version 1: scheduled downloads, a built-in player, iPhone, DRM services.

## Pornhub requirement

"Works on everything" means:

- video links on every address the site uses (.com, .net, .org, country subdomains, embed links)
- short videos and GIFs
- playlists, model, pornstar, user and channel pages, with a list to pick from before anything downloads
- every quality the site offers

The site refuses the engine's request for a video page on phones. The app reads that page itself and gives the engine the
address of the video.

Limits the app cannot remove: deleted or disabled videos, paid videos the account has not bought, and networks or
countries where the site is blocked. Each gets its own plain message.

## Parts

| Part | Job | Depends on |
|---|---|---|
| `core` (plain Kotlin) | Find links in shared text, turn site links into a form the engine reads, choose formats, build engine options, parse progress, classify errors | nothing from Android |
| `Engine` | Start yt-dlp, read information, download, cancel, update itself | youtubedl-android 0.18.1 |
| `DownloadService` | Foreground service with the queue, two downloads at a time, notification | Engine, DownloadStore |
| `DownloadStore` | Queue and history on disk, survives a restart | - |
| `MediaSaver` | Move the finished file into the gallery or the hidden folder | MediaStore |
| `SignIn` | Site's own page in a WebView; exports cookies for that site only | WebView |
| `Updater` | New app versions from GitHub releases, taken from CleanShare | - |
| Screens | Compose: downloads, format sheet, list picker, sites, settings | view models |

The screens never call the library directly, only `Engine`, so the library can be replaced.

## Flow

1. A link arrives by Share or Paste. `core` extracts and normalises it.
2. A page with several videos becomes a list to pick from, 50 at a time. A page with one video goes on directly.
   The engine reads title, thumbnail, length and formats. The sheet offers the real qualities and "audio only".
3. The download enters the queue and runs in the service, in the app's own folder.
4. The finished file moves to Movies or Music through MediaStore, or to the hidden folder.

## Hidden files

A switch in settings and on each download. Hidden files stay in the app's private storage: no gallery, no other app,
no thumbnails in notifications. Uninstalling the app deletes them, and the switch says so.

## Sign-in

- Optional and per site. Offered when the engine reports that a login is needed.
- The app never reads or stores the password, only the cookies of the site's own domains.
- Cookies are stored encrypted with a Keystore key, excluded from backup, written to a private temporary file only
  while the engine runs, and never logged.
- "Sign out" deletes the stored cookies and the WebView's cookies for that site.
- The sign-in page warns that Instagram and Facebook may restrict accounts used with downloaders.

## Updates

- App: same method as CleanShare. Checks package name, higher version code and same signing key before installing.
- Engine: once a day and by button. Downloads yt-dlp from its GitHub release, checks the signature of its
  SHA2-256SUMS against the key shipped in the app, then the checksum, runs `--version`, and keeps the previous copy if anything fails.

## Errors

Every engine error maps to one of: sign-in needed, not available, blocked on this network, site changed (offer an
engine update and retry), no internet, no space, unsupported link, unknown (with a copyable report without cookies
or links).

## Tests

- `core`: unit tests, including real engine output for each error.
- App: Robolectric tests for queue, sign-in storage, updater and screens, with screenshots.
- Engine: on a real Android system, download one public video per site and check that the file plays.
- Not finished until the owner's own phone has downloaded from all four sites.
