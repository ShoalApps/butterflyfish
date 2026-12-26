<p align="center"><a href="https://shoalapps.github.io/"><img src="https://raw.githubusercontent.com/ShoalApps/shoalapps.github.io/main/assets/readme/butterflyfish.svg" alt="CuttleFeed - one of the Cuttle Apps, with the rest of the family" width="100%"></a></p>

*Formerly Blobfish.*

A Material You client for Bluesky, RSS and Lemmy, with an X tab, part of [Cuttle Apps](https://shoalapps.github.io): open-source Android apps
that take on your wallpaper's colours.

- Jetpack Compose and Material 3 Expressive: wallpaper colours, a navigation rail on big screens,
  segmented settings and Expressive motion
- Talks to Bluesky directly over the AT Protocol; browse Discover, profiles and threads signed out
- Unfinished posts stay as drafts, with their pictures, for each account and reply
- Sign in with an app password for your timeline, notifications, likes, reposts, follows and posting
- Post pictures and videos, with alt text. Large videos are made smaller on the phone first
- Share links, pictures and videos into it from other apps. Links get a preview card
- Write a thread and post all of it at once
- Save posts, quote them, choose who can reply, and see who liked, reposted or quoted a post
- Find, preview, pin and reorder feeds; search with suggestions, trending topics and filters
- Block, mute and report accounts, mute threads, and see followers you know
- Unread badge, grouped notifications and optional phone notifications, direct messages included, checked on Bluesky and Lemmy directly
- Bluesky direct messages: send posts to friends, chats, requests, reactions, muting and leaving
- RSS, Atom and JSON feeds: add any website, read articles in a clean reader, whole even when the feed only gives the opening lines, star and search them, get phone notifications from the feeds you choose, and import or export your list (OPML)
- Podcasts from those feeds, with the screen off too, at the speed you like and with a sleep timer, carrying on where you stopped
- Lemmy: browse communities on any server without an account, or sign in to post, vote, save, subscribe and reply, with as many accounts as you like. Replies to you show in Notifications, and Search finds communities
- One Home for all of it, newest first, or one source at a time
- Videos to swipe through full screen, from Bluesky's video feed or the people you follow
- A full-screen video player: double-tap to skip, hold for double speed, captions, speed and quality, a small window (picture-in-picture), and the screen stays on while it plays
- Pitch black theme and a post text size
- mu-style formatting: fenced code blocks with syntax highlighting and `inline code`, alongside Bluesky's links, mentions and hashtags
- Updates itself from GitHub releases (Android asks first)

- **Hidden follows** save Bluesky profiles on this device and read their public posts without signing in to the feed request or creating a follow. Find them under Home → Hidden follows. Public reads still contact the feed provider.
- **Show only NSFW posts** in Moderation filters Bluesky feeds and post search by content labels while retaining existing moderation rules.

## Getting the APK

Every push to `main` builds a signed release. Install `CuttleFeed.apk` from the newest
[release](https://github.com/ShoalApps/butterflyfish/releases/latest).

## Privacy

No servers, analytics or ads. The app talks to Bluesky (and your own PDS when signed in), X (x.com) if you use the X tab, the websites whose feeds you add, websites you link to while writing a post (for the preview), the Lemmy server you choose, and, once a day,
asks GitHub whether there's a newer version. Your sessions, feeds and articles are stored only on your phone. Direct messages go between the app and Bluesky, through your own server, and aren't kept on the phone. Pictures in posts and articles come straight from wherever they're hosted.

## Licence

Free software under the **GNU General Public License v3.0 or later**. See [LICENSE](LICENSE).

CuttleFeed was called Butterflyfish until December 2026, and Blobfish before that. The Android package name keeps the old one so that updates still install.

CuttleFeed is not affiliated with, endorsed by or sponsored by Bluesky Social PBC.

## Privacy and legal

No ads, no tracking, nothing sent to us unless you agree to anonymous error reports. See the [privacy policy](https://shoalapps.github.io/privacy.html) and [legal notices](https://shoalapps.github.io/legal.html).

## Support

Cuttle Apps are free, open source and have no ads. If you'd like to help keep them going, you can [support them on Liberapay](https://liberapay.com/ShoalApps).

## Release notes

Update `app/src/main/assets/whats-new.json` with each release. Notes ship with the APK, appear once per installed version and can be reopened from Settings. `ci/release_notes.py` puts them under "What's new" in the GitHub release, which the Shoal website reads; when they haven't changed, the release lists its commits instead. Keep them specific to changes in that release.

## App language

The apps follow Android's system language by default, with an App language picker in Settings and right-to-left layout support. Translations are bundled and work offline. Coverage varies: many phrases are automatically translated, community catalogues may be partial, and missing strings fall back to British English. See `tools/README.md` and `app/src/main/assets/i18n/coverage.json` for maintenance and actual coverage.

## Staying up to date

The [feature parity tracker](compat/FEATURES.md) records current coverage and the work ahead for Bluesky and X.

Settings → **Staying up to date** shows the bundled Bluesky schema date and source commit,
partial feature coverage, features still to add, and local counts of unrecognised type names.
Unknown Bluesky embeds, feed reasons and facets keep the readable post and offer **Open on
Bluesky**. Counts stay on the device, contain no post content, and are capped at 100 names per service.

The six-hour Bluesky follower snapshots public `bluesky-social/atproto` lexicons, records its
commit and `bluesky-social/social-app`'s commit, reports differences, and accepts updates only
after the release build and JVM tests pass. A bot push explicitly dispatches the release workflow.
New data can flow automatically; new screens and rendering still need building. New features
are informational; removal of declared supported data fails validation. See
[`compat/bluesky/REPORT.md`](compat/bluesky/REPORT.md) and the single **Bluesky changed: features to add** issue.

X has no public client source: reading follows responses delivered to X's website. A daily
watcher can record verified public API tracker commits and update one **X changes to check**
issue; it never copies their code or automatically edits the app. X home feeds stay in session memory only; viewer name, handle
and picture are cached privately and cleared on explicit X sign-out.
