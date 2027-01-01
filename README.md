# SaveIt

An Android app that saves videos from links, and photos from Instagram. Share a post to SaveIt, choose the quality, and it lands in your gallery.

It uses [yt-dlp](https://github.com/yt-dlp/yt-dlp), which reads many sites, including Instagram, Facebook, TikTok and Pornhub. Sites change often, so no downloader works on every link every day.

## Install

1. Get the APK from [Releases](../../releases/latest). Take `arm64-v8a`. Only old phones need `armeabi-v7a`. Android 10 or newer.
2. Open it on your phone and allow the install when asked.

On Samsung phones, Auto Blocker has to be off while you install or update. Turn it on again afterwards. When an update is waiting, SaveIt's settings have a button that opens the phone's security settings, where Auto Blocker is.

## Use

- **Save:** tap Share on a video in any app and pick SaveIt, or paste a link.
- **Choose:** video quality, or audio only.
- **Pages with several videos:** SaveIt lists what it found, and you pick. This also works when you share a web page from your browser.
- **Instagram:** stories, highlights, posts and reels, with their photos. You see small pictures and tick what you want.
- **Check Instagram:** this button on the home screen opens the site inside SaveIt, after you sign in. Open a story, post or reel and tap Save. In a search, in Explore or on a profile, tap "Choose from this page" and tick the pictures you want. Watching a story there counts as a normal view.
- **Stories without a share button:** share the person's profile to SaveIt instead. It lists their stories of the moment.
- **Pornhub lists:** playlists, model, pornstar, user and channel pages open as a list to choose from.
- **Hide:** keep a video out of the gallery. Only SaveIt can open it, and uninstalling SaveIt deletes it.

## When a site stops working

Open Settings and update the download engine. The app also looks once a day. If that does not help, tap Copy report and [open an issue](../../issues/new/choose).

## Signing in

Some posts need an account. SaveIt opens the site's own sign-in page and keeps the session on your phone, encrypted. It never stores your password. Sign out deletes the session.

Sites can restrict accounts that are used with downloaders. Use a spare account.

## Privacy

SaveIt has no server, no ads and no tracking. It connects to the site you download from and to GitHub for updates.

## What it cannot do

Netflix and other services with copy protection do not work. Neither do removed videos, or videos your account cannot see.

SaveIt does not save view-once pictures or anything else from private messages. The sender chose that they disappear.

Save only what you have the right to save, and follow the rules of the site.

## Check a download

Every release is signed with the same key. Certificate SHA-256:

`23880563e9574dc35470ba8d85b16398073a0f75ccdf74a285e4b32cc12d75bd`

## Build

JDK 21 and the Android SDK: `gradle :app:assembleDebug`.

## License

[GPL-3.0](LICENSE). Other people's parts are listed in [THIRD-PARTY.md](THIRD-PARTY.md).
