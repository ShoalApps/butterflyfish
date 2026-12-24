# CuttleFeed feature parity

Use this alongside the [Bluesky lexicon report](bluesky/REPORT.md) and [X tracker](x/README.md). A parser, an API endpoint and a complete user flow are separate milestones. Verify each flow with fixtures and a live test account before calling it complete.

| Area | CuttleFeed today | Bluesky work | X work |
| --- | --- | --- | --- |
| Accounts | Bluesky sessions, account switching and PDS configuration. X web session. | Verify OAuth scopes and refresh, then account lifecycle, handle, app-password and safety settings. | Map web sign-in and account switching. Evaluate official user-auth access before native account management. |
| Feeds and discovery | Bluesky Discover, Following, and a Feeds screen to find, preview, pin, reorder and remove feeds and lists. X home and Following. | Starter packs and list management. | Trends, topics, Lists and Communities. Verify which flows have documented access. |
| Search | Bluesky posts and people, with Top/Latest and author, date and language filters for posts, typeahead, recent searches, trending topics and cursor paging. X search. | Verify filters with a live account. | Verify search filters, account results, media and paging. |
| Posts and threads | Bluesky text and image posts, replies, quotes, local drafts, languages, thread and quote controls, likes, reposts, engagement lists, reply sorting and deletion of your own posts. Native X timeline and composer paths. | Add video upload and link cards. Editing gates after posting. Verify server drafts. | Verify quote posts, editing, media, polls, long posts, drafts and scheduling. Preserve service-specific eligibility. |
| Profiles and relationships | Bluesky profile editing, followers, following, known followers, follow actions and your likes. X profile reading. | Verify profile field preservation, avatar removal, pinned posts, profile tabs, verification and live status. | Audit profile editing, pinned posts, private accounts, follow requests, verification and profile tabs. |
| Saved content | Local Bluesky drafts and private server bookmarks. | Verify bookmark add/remove and paging with a live account. | Verify authenticated bookmarks and folder lookup through the documented API. |
| Notifications | Bluesky notification list with grouping, activity filters, unread badge, mark-all-as-read and an optional 15-minute background check. | Add server preferences and push registration. | Audit mentions, activity filters and delivery. |
| Messages | No shared native inbox. | Add requests, conversation paging, send, read state, mute and reporting using the chat service. | Evaluate documented DM access and separate any web-only messaging experiences. |
| Moderation and safety | Bluesky blocks, mutes, thread mutes, reports to Bluesky's moderation service, content preferences and label handling. | Audit muted words, moderation lists, labelers, hidden replies and context across feeds, search and threads. | Verify blocks, mutes, reports, sensitive media, reply controls and private-account restrictions. |
| Media and live | Image and video playback, image viewer and data saver. | Cover GIFs, captions, alt text, live badges and supported embeds. | Audit uploads, GIFs, captions, autoplay, live video and Spaces. |
| Platform-specific services | Separate Bluesky and X surfaces. | Track contact discovery, age assurance, account status and external integrations in the lexicon report. | Track Articles, monetisation, subscriptions, analytics and creator features. Mark official-app-only or entitlement-gated flows individually. |

## RSS and Lemmy

| Area | CuttleFeed today | Still to do |
| --- | --- | --- |
| RSS | RSS, Atom and JSON feeds, finding a website's feed, folders, a reader, stars, read marks, OPML import and export. All kept on the phone. | Background checks, notifications, search. |
| Lemmy | API v3 (0.19, and 1.0 through its compatibility routes). Reading without an account, sign-in with two-factor codes, communities, sorting, comments, votes, saves, subscriptions and replies. | Verify with a live account. Writing posts, editing, inbox, reports, blocks, and API v4. |
| Home | All mixes Bluesky, RSS and Lemmy subscriptions, newest first. X stays its own page. | Verify scrolling with many feeds. |

## Implementation order

1. Make existing paths reliable. Cover pagination, retry, stale responses, action state, thread completeness and moderation before expanding the same surfaces.
2. Add daily-use Bluesky features. Bookmarks, search, notification state, quotes and feed management are built; verify them with a live account. Follow with chat, list management and video upload.
3. Validate the X access model for each feature. Keep credentials and content scoped to their service. Treat a documented endpoint, account entitlement and a working integration as separate checks.
4. Measure cold start, time to first feed item, scroll frame timing, memory and request counts on the same device and network before and after performance changes.

References: [Bluesky API](https://docs.bsky.app/docs/api/app-bsky-feed-get-feed), [Bluesky client](https://github.com/bluesky-social/social-app), [X API](https://docs.x.com/llms.txt).
