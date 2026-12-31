# Check Instagram: design

Approved by the owner 2027-01-01.

## Goal

Look around Instagram inside SaveIt, signed in, and choose what to save: photos and videos of stories, highlights, posts
and reels.

Out of scope on purpose: view-once pictures and everything else in private messages.

## How it works

- `BrowseActivity` shows Instagram's own site with the saved sign-in. No other site opens in it.
- A button at the foot says what it would save. It follows the address, which the site changes without loading a page.
  In the feed the page itself is asked for the post in the middle of the screen, and the answer counts only if it is a post.
- The button reads the whole story, highlight or post through `InstagramReels`, not only what is on screen. The sheet
  shows small pictures. The story on screen is ticked already.
- Downloads run in the same queue as all others, so browsing can go on.
- If the site ended the session, the sign-in page opens and leads back here.

## Cookies

All web pages of an app share one store. `WebSession` fills it when a page opens and empties it when the last page
closes, or at the next start if the app was killed. A renewed sign-in goes back into `CookieVault`.

## Known risks

- Sites can restrict accounts used with downloaders. One visit serves all downloads of a reel for ten minutes.
- The feed is found by its `article` elements. If the site changes them, the button asks to open the post first.
