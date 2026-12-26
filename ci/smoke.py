#!/usr/bin/env python3
"""
Runs the app on an Android emulator the way it's released, with unused code taken out, and fails if
something that should work doesn't: both ways of signing in, reading, liking, video, RSS and Lemmy. It talks
to ci/pretend_servers.py, so no account is needed and nothing depends on anyone's server being up.
Usage: python3 ci/smoke.py app-release.apk
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import pretend_servers

PKG = "io.github.shoalapps.blobfish"
HOST = "10.0.2.2:8443"  # this computer, as the emulator sees it
OUT = "shots"
CERTS = "/system/etc/security/cacerts"
POPUPS = [("Let's dive in", None), ("No thanks", None), ("Dismiss", "A new version of CuttleFeed is ready"),
          # Android's own parts being slow to start on a busy computer. The app itself hanging still fails.
          ("Wait", "Pixel Launcher isn't responding"), ("Wait", "System UI isn't responding")]
shots = 0


def sh(*cmd, timeout=90, ok=False):
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if ok and r.returncode:
        raise SystemExit(f"{' '.join(cmd)} failed: {r.stdout}{r.stderr}")
    return r.stdout + r.stderr


def adb(command, **kw):
    return sh("adb", "shell", command, **kw)


def nodes():
    """Everything on screen that has words: (words, middle x, middle y)."""
    adb("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml")
    try:
        root = ET.fromstring(subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True, timeout=60).stdout)
    except ET.ParseError:
        return []
    found = []
    for n in root.iter("node"):
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds", "[0,0][0,0]")))
        for words in (n.get("text"), n.get("content-desc")):
            if words:
                found.append((words, (x1 + x2) // 2, (y1 + y2) // 2))
    return found


def shot(name):
    global shots
    shots += 1
    with open(f"{OUT}/{shots:02d}-{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)


def crashed():
    return "FATAL EXCEPTION" in sh("adb", "logcat", "-d", "-b", "crash")


class Failed(Exception):
    pass


def fail(why):
    shot("failed")
    print(f"\nFAILED: {why}\nOn screen: {[n[0] for n in nodes()]}")
    print("Last requests:", [(m, p) for m, p, _ in pretend_servers.seen[-25:]])
    print(sh("adb", "logcat", "-d", "-b", "crash")[-6000:])
    raise Failed(why)


def see(words, exact=False, seconds=30, scroll=False):
    """Waits for words to be on screen and returns where they are."""
    end = time.time() + seconds
    while time.time() < end:
        screen = nodes()
        # What's new, the question about error reports and, as a pull request's build is numbered lower
        # than the latest release, the offer to update. Each comes up in its own time, over anything.
        shown = {n[0] for n in screen}
        button = next((b for b, title in POPUPS if b in shown and (title is None or title in shown)), None)
        if button:
            _, x, y = next(n for n in screen if n[0] == button)
            adb(f"input tap {x} {y}")
            time.sleep(1.5)
            continue
        for n in screen:
            if n[0] == words if exact else words.lower() in n[0].lower():
                print(f"ok: {words}", flush=True)
                return n
        if crashed():
            fail(f"the app crashed before '{words}' showed")
        if scroll:
            adb("input swipe 540 1300 540 600 300")
        time.sleep(1)
    fail(f"'{words}' never showed")


def tap(words, exact=True, **kw):
    _, x, y = see(words, exact, **kw)
    adb(f"input tap {x} {y}")
    time.sleep(1.5)


def on_screen(words):
    return any(words.lower() in n[0].lower() for n in nodes())


def until(shows, act, tries=4, seconds=8):
    """Does it again if nothing came of it: a busy emulator drops touches. Whether it worked is for see() to say."""
    for _ in range(tries):
        act()
        end = time.time() + seconds
        while time.time() < end:
            if on_screen(shows):
                return
            time.sleep(1)


def settle(most=180):
    """Waits for the phone to finish what it does after starting; it's too busy to notice touches until then."""
    end = time.time() + most
    while time.time() < end:
        load = float((adb("cat /proc/loadavg").split() or ["99"])[0])
        if load < 4:
            break
        time.sleep(5)
    print(f"(load {load})", flush=True)


def write(field, text):
    tap(field)
    adb(f"input text '{text}'")
    time.sleep(1)


def asked(what, test, seconds=20):
    """Waits for the app to have asked a server for something."""
    end = time.time() + seconds
    while time.time() < end:
        if any(test(m, p, b) for m, p, b in list(pretend_servers.seen)):
            print(f"ok: {what}", flush=True)
            return
        time.sleep(1)
    fail(f"the app never sent: {what}")


def launch(link=None):
    adb(f"am start -W -n {PKG}/.MainActivity" + (f" -a android.intent.action.VIEW -d '{link}'" if link else ""))
    time.sleep(3)


def trust_this_computer():
    """Makes a certificate for the pretend servers and has the emulator trust it."""
    sh("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-keyout", "/tmp/smoke.key", "-out", "/tmp/smoke.pem",
       "-subj", "/CN=CuttleFeed smoke test", "-addext", "subjectAltName=IP:10.0.2.2", ok=True)
    name = sh("openssl", "x509", "-subject_hash_old", "-noout", "-in", "/tmp/smoke.pem", ok=True).split()[0] + ".0"
    sh("adb", "root")
    sh("adb", "wait-for-device")
    time.sleep(2)
    sh("adb", "push", "/tmp/smoke.pem", f"/data/local/tmp/{name}", ok=True)
    # The system folder can't be written to, so a copy with one more certificate goes on top of it.
    print(adb(f"mkdir -p /data/local/tmp/certs && cp {CERTS}/* /data/local/tmp/certs/ && mount -t tmpfs tmpfs {CERTS} && "
              f"cp /data/local/tmp/certs/* /data/local/tmp/{name} {CERTS}/ && chmod 644 {CERTS}/* && chcon u:object_r:system_file:s0 {CERTS} {CERTS}/* && ls {CERTS} | wc -l", ok=True))


def choose_server():
    launch("blobfish://signin")
    see("Sign in with Bluesky")
    tap("Hosting provider", exact=False)
    tap("Custom")
    until(HOST, lambda: write("Address", HOST))
    tap("Save")
    see(HOST)


def signed_in():
    """Home and notifications for an account, still there after the app is closed and opened again."""
    launch()
    see("Hello from the pretend server")
    adb(f"am force-stop {PKG}")
    launch()
    see("Hello from the pretend server")
    see("A post with a quote inside")


def app_password():
    see("Home", exact=True)
    shot("home")
    choose_server()
    write("Your handle (optional)", "tester")
    tap("Use an app password instead", scroll=True)
    adb("input swipe 540 1300 540 500 300")
    write("App password", "wrong")
    tap("Sign in with app password", scroll=True)
    see("Invalid identifier or password", scroll=False)
    adb("input swipe 540 1300 540 500 300")
    # The field shows dots now, so its label is what's left to find it by.
    tap("App password", exact=True)
    adb("input keyevent KEYCODE_MOVE_END; input keyevent 67 67 67 67 67; input text app-pass")
    tap("Sign in with app password", scroll=True)
    signed_in()
    shot("timeline")
    tap("Like", exact=False)
    asked("a like", lambda m, p, b: p.endswith("putRecord") and b.get("collection") == "app.bsky.feed.like")
    tap("Hello from the pretend server")
    see("A reply in the thread")
    shot("thread")
    launch("blobfish://notifications")
    see("Fran Friend")
    shot("notifications")
    launch("blobfish://you")
    see("A pretend profile")
    tap("Settings")
    see("Signed in as @tester.test")
    shot("settings")


def own_page():
    choose_server()
    tap("Continue to Bluesky", scroll=True)
    asked("a proved sign-in request", lambda m, p, b: p == "/par" and b.get("code_challenge_method") == "S256")
    time.sleep(3)
    # The page itself would open in a browser; this is it sending you back.
    launch(f"io.github.shoalapps:/oauth/blobfish?state={pretend_servers.oauth['state']}&iss=https%3A%2F%2F{HOST}&code=good")
    asked("a proved token request", lambda m, p, b: p == "/token" and b.get("code") == "good")
    signed_in()
    shot("timeline-oauth")


def awake():
    return "mWakefulness=Awake" in adb("dumpsys power")


def video():
    """Plays a video past the time the screen would turn off, then pauses it and lets the phone sleep."""
    adb(f"am force-stop {PKG}")
    launch()
    see("A post with a video", scroll=True)
    tap("Play video", scroll=True)
    asked("the video", lambda m, p, b: p == "/clip.ts")
    try:
        # Only now, or the screen would go off while the test is still looking for the button.
        adb("settings put system screen_off_timeout 10000")
        adb("svc power stayon false")
        time.sleep(20)
        shot("video")
        if not awake():
            fail("the screen went off while a video was playing")
        print("ok: the screen stays on while it plays", flush=True)
        adb("svc power stayon true")
        # A tap in the middle brings the controls back, and the next lands on Pause.
        adb("input tap 540 1200")
        time.sleep(1)
        adb("input tap 540 1200")
        see("Play", exact=True)
        for words in ("Close", "Mute", "Speed and quality", "Turn the screen", "Forward 10 seconds"):
            see(words, exact=True)
        shot("video-paused")
        adb("svc power stayon false")
        for _ in range(40):
            if not awake():
                break
            time.sleep(1)
        else:
            fail("the screen stayed on with the video paused")
        print("ok: the screen turns off once it's paused", flush=True)
    finally:
        adb("settings put system screen_off_timeout 1800000")
        adb("svc power stayon true")
        adb("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        time.sleep(2)
    tap("Play")
    time.sleep(1)
    until("A post with a video", lambda: adb("input swipe 540 900 540 1700 200"))
    see("A post with a video")
    tap("Play video")
    time.sleep(5)
    adb("input keyevent KEYCODE_HOME")
    time.sleep(3)
    if not re.search(r"[wW]indowingMode=pinned", adb("dumpsys activity activities")):
        fail("the video didn't shrink to a small window")
    print("ok: a small window after leaving the app", flush=True)
    launch()
    shot("small-window")
    see("A post with a video")
    if not re.search(r"[wW]indowingMode=pinned", adb("dumpsys activity activities")):
        fail("the small window went when the app was opened again")
    print("ok: the small window stays over the app", flush=True)


def notifications_clear():
    adb(f"am force-stop {PKG}")
    pretend_servers.notices_seen.clear()
    launch()
    see("Notifications, 2 unread", exact=True)
    until("followed you", lambda: on_screen("2 unread") and tap("Notifications, 2 unread"))
    see("followed you")
    asked("marked them as read", lambda m, p, b: p.endswith("notification.updateSeen"))
    for _ in range(10):
        if not any("unread" in n[0] for n in nodes()):
            break
        time.sleep(1)
    else:
        fail("the unread number stayed after opening Notifications")
    print("ok: the unread number is gone", flush=True)
    shot("notifications-read")
    time.sleep(65)
    if any("unread" in n[0] for n in nodes()):
        fail("the unread number came back")
    print("ok: and it stays gone", flush=True)


def videos():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Videos")
    see("The first video to swipe")
    time.sleep(4)
    shot("videos")
    until("The second video to swipe", lambda: adb("input swipe 540 1700 540 400 500"))
    see("The second video to swipe")
    time.sleep(2)  # a tap while the page still moves only stops it
    def likes():
        return len([1 for _, p, b in pretend_servers.seen if p.endswith("putRecord") and b.get("collection") == "app.bsky.feed.like"])
    before = likes()
    # adb can't promise how far apart two taps land, so try a few gaps. Liking twice does nothing.
    for gap in (.12, .06, .2, .01, .15, .1):
        adb(f"input tap 540 1000 & sleep {gap}; input tap 540 1000; wait")
        time.sleep(3)
        if likes() > before:
            print(f"(two taps {gap} s apart)", flush=True)
            break
    else:
        fail("a double tap didn't like the video")
    print("ok: double-tap to like", flush=True)
    shot("videos-second")
    tap("Following")
    see("A post with a video")
    adb("input tap 540 1000")
    time.sleep(1)
    see("Paused", exact=True)
    print("ok: a tap pauses", flush=True)
    tap("Back")
    see("Feeds")


def post_video():
    """Picks a video that has to be redone on the phone, and posts it."""
    adb(f"am force-stop {PKG}")
    sh("adb", "push", os.path.join(os.path.dirname(os.path.abspath(__file__)), "upload.webm"), "/sdcard/Movies/upload.webm", ok=True)
    adb("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/upload.webm")
    adb("content call --uri content://media --method scan_volume --arg external_primary")
    launch()
    tap("New post")
    tap("Add a video")
    tap("Video taken on", exact=False)
    # Android's own picker may want a second button, depending on its version.
    time.sleep(2)
    button = next((n for n in nodes() if n[0] in ("Add", "Done")), None)
    if button:
        adb(f"input tap {button[1]} {button[2]}")
    see("+ALT")
    shot("video-to-post")
    tap("Post", exact=True)
    asked("the video", lambda m, p, b: p.endswith("uploadBlob") and b["type"] == "video/mp4" and b["start"][4:8] == b"ftyp", seconds=120)
    asked("the post with it", lambda m, p, b: p.endswith("Record") and b.get("collection") == "app.bsky.feed.post" and b["record"]["embed"]["video"]["ref"]["$link"] == "bafyvideo"
          and b["record"]["embed"]["aspectRatio"] == {"width": 640, "height": 360})


def share():
    """Shares a link and a picture into the app, as other apps do."""
    adb(f"am force-stop {PKG}")
    page = "https://10.0.2.2:8443/page"
    adb(f"am start -W -n {PKG}/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Worth a read {page}'")
    see("A page & its preview")
    see("What the page is about")
    shot("link-preview")
    tap("Post", exact=True)
    asked("the page's picture", lambda m, p, b: p.endswith("uploadBlob") and b["type"] == "image/jpeg")
    asked("the post with a preview", lambda m, p, b: p.endswith("Record") and b.get("collection") == "app.bsky.feed.post" and b["record"]["text"] == f"Worth a read {page}"
          and b["record"]["embed"]["external"] == {"uri": page, "title": "A page & its preview", "description": "What the page is about", "thumb": b["record"]["embed"]["external"].get("thumb")}
          and b["record"]["embed"]["external"]["thumb"]["ref"])
    with open("/tmp/shared.png", "wb") as f:
        f.write(pretend_servers.picture())
    sh("adb", "push", "/tmp/shared.png", "/sdcard/Pictures/shared.png", ok=True)
    adb("content call --uri content://media --method scan_volume --arg external_primary")
    found = adb("content query --uri content://media/external/images/media --projection _id:_display_name")
    print(found)
    number = re.search(r"_id=(\d+), _display_name=shared.png", found).group(1)
    # As the shell user: Android doesn't let root hand out access to a picture.
    # Android adds the extra's address to what's handed out when an app shares, but not for this command, so it's named twice.
    address = f"content://media/external/images/media/{number}"
    print(adb(f"su shell am start -W -n {PKG}/.MainActivity -a android.intent.action.SEND -d {address} -t image/png --grant-read-uri-permission --eu android.intent.extra.STREAM {address}"))
    see("+ALT")
    see("1/4")
    shot("shared-picture")
    tap("Post", exact=True)
    asked("the post with the picture", lambda m, p, b: p.endswith("Record") and b.get("collection") == "app.bsky.feed.post" and len(b["record"].get("embed", {}).get("images", [])) == 1)


def thread():
    adb(f"am force-stop {PKG}")
    launch()
    tap("New post")
    tap("What's up?", exact=False)
    adb("input text 'Part%sone'")
    tap("Add another post")
    tap("What's up?", exact=False)
    adb("input text 'Part%stwo'")
    see("Part one")
    see("Post all")
    shot("thread")
    # Going back to the first one and changing it keeps the second.
    tap("Part one")
    adb("input text '%sagain'")
    see("Part two")
    tap("Post all")

    def whole(m, p, b):
        if not p.endswith("repo.applyWrites"):
            return False
        one, two = (w["value"] for w in b["writes"])
        first = f"at://{b['repo']}/app.bsky.feed.post/{b['writes'][0]['rkey']}"
        return (one["text"], two["text"]) == ("Part one again", "Part two") and "reply" not in one and two["reply"]["root"] == two["reply"]["parent"] and two["reply"]["parent"]["uri"] == first
    asked("the whole thread at once", whole)


def messages():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Notifications")
    tap("Messages")
    see("Requests")
    tap("A pretend message")
    tap("Write a message")
    adb("input text 'Hello%sback'")
    asked("marked the chat as read", lambda m, p, b: p.endswith("convo.updateRead") and b.get("convoId") == "talk")
    tap("Send")
    asked("sent the message", lambda m, p, b: p.endswith("convo.sendMessage") and b["message"]["text"] == "Hello back")
    see("Hello back")
    shot("messages")
    # Opens Notifications itself, not the chat left open there.
    launch("blobfish://notifications")
    tap("Home")
    see("Hello from the pretend server")
    tap("More")
    tap("Send in a message")
    tap("Fran Friend")
    tap("Add some words, if you like")
    adb("input text 'Look'")
    shot("send-post")
    tap("Send")
    asked("sent the post along", lambda m, p, b: p.endswith("convo.sendMessage") and b["message"]["text"] == "Look" and b["message"]["embed"]["record"]["uri"].startswith("at://"))


def rss():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Feeds")
    tap("RSS")
    write("Website or feed address", f"{HOST}/feed.xml")
    tap("Add feed")
    see("Pretend News")
    shot("rss-feeds")


def lemmy():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Feeds")
    tap("Lemmy")
    tap("Choose a server")
    tap("Address")
    # Empties the box both ways, as the tap leaves the cursor somewhere in the suggested address.
    adb("input keyevent " + "67 " * 20 + "112 " * 20)
    time.sleep(1)
    adb(f"input text {HOST}")
    time.sleep(1)
    tap("Use this server")
    see("without an account")
    tap("Sign in")
    write("Username or email", "lemtester")
    write("Password", "lemmy-pass")
    tap("Sign in")
    see("Signed in as lemtester")
    shot("lemmy-server")


def one_home():
    adb(f"am force-stop {PKG}")
    launch()
    tap("All")
    for words in ("Hello from the pretend server", "The first article", "A pretend Lemmy post"):
        see(words, scroll=words != "Hello from the pretend server")
    shot("all")
    adb(f"am force-stop {PKG}")
    launch()
    # The chip, not the label on a card.
    tap("Lemmy")
    tap("A pretend Lemmy post")
    see("A pretend comment")
    tap("Upvote")
    asked("a Lemmy vote", lambda m, p, b: p.endswith("post/like") and b.get("score") == 1)
    shot("lemmy-post")
    adb(f"am force-stop {PKG}")
    launch()
    tap("RSS")
    tap("The first article")
    see("Words inside the")
    shot("article")
    tap("Show the whole article")
    see("Paragraph five of the story")
    if on_screen("The menu, which"):
        fail("the website's menu is in the article")
    tap("Always show whole articles from Pretend News", scroll=True)
    see("Stop always showing whole articles", scroll=True)
    shot("whole-article")
    adb("input keyevent KEYCODE_BACK")
    # It's been read, so it has left the unread ones.
    tap("All articles")
    tap("The first article")
    see("Paragraph five of the story")


def podcast():
    """Plays an episode with the screen off, then stops the app and carries on from the same place."""
    def state():
        """What Android's own media controls show for the app: whether it plays, and where it is."""
        part = adb("dumpsys media_session").split(f"package={PKG}", 1)
        found = re.search(r"state=PlaybackState \{state=(?:\w+\()?(\d+)\)?, position=(\d+)", part[1]) if len(part) > 1 else None
        return (int(found[1]), int(found[2])) if found else (0, 0)
    adb(f"am force-stop {PKG}")
    launch()
    tap("RSS")
    tap("All articles")
    tap("The first article")
    tap("Listen to this episode")
    see("Pause", exact=True, seconds=60)
    asked("the episode", lambda m, p, b: p == "/episode.wav")
    see("Forward 30 seconds", exact=True)
    shot("podcast")
    tap("Sleep timer")
    tap("30 minutes")
    see("Stops in 30 min", exact=True)
    shot("podcast-timer")
    tap("Forward 30 seconds")
    tap("Back")
    # The bar above the tabs, with the episode's name.
    see("Pause", exact=True)
    shot("podcast-bar")
    try:
        adb("input keyevent KEYCODE_HOME")
        adb("svc power stayon false; input keyevent KEYCODE_SLEEP")
        time.sleep(15)
        if awake():
            fail("the screen didn't go off")
        playing, _ = state()
        if playing != 3:
            print(adb("dumpsys media_session")[:3000], flush=True)
            fail(f"the episode stopped with the screen off (state {playing})")
        print("ok: it plays with the screen off", flush=True)
    finally:
        adb("svc power stayon true")
        adb("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        time.sleep(2)
    adb("input keyevent KEYCODE_MEDIA_PAUSE")
    launch()
    see("Play", exact=True)
    print("ok: paused from outside the app", flush=True)
    adb(f"am force-stop {PKG}")
    launch()
    tap("RSS")
    tap("All articles")
    tap("The first article")
    see("Carry on from")
    shot("podcast-carry-on")
    tap("Carry on from", exact=False)
    see("Pause", exact=True)
    time.sleep(3)
    _, at = state()
    if at < 30_000:
        fail(f"it started again at {at} ms")
    print(f"ok: it carried on at {at} ms", flush=True)
    tap("Close", exact=True)
    see("Carry on from")


def lemmy_extras():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Notifications")
    tap("Lemmy · 1")
    see("rae@example.com replied to you")
    shot("lemmy-notifications")
    tap("rae@example.com replied to you", exact=False)
    see("One conversation")
    see("A pretend answer to you")
    asked("marked the reply as read", lambda m, p, b: p.endswith("comment/mark_as_read") and b.get("comment_reply_id") == 31 and b.get("read") is True)
    shot("lemmy-conversation")
    tap("Show all comments")
    see("Sort comments")
    adb(f"am force-stop {PKG}")
    launch()
    tap("Search")
    write("Search Bluesky and Lemmy", "testing")
    adb("input keyevent KEYCODE_ENTER")
    tap("Communities")
    see("Testing", exact=True)
    asked("searched the Lemmy server", lambda m, p, b: p.endswith("/search"))
    shot("lemmy-search")
    tap("Articles")
    see("None of your feeds")
    tap("Clear search")
    write("Search Bluesky and Lemmy", "FIRST%spretend")
    adb("input keyevent KEYCODE_ENTER")
    see("The first article")
    shot("article-search")
    tap("Communities")
    tap("Testing")
    see("12 subscribers")


def lemmy_write():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Lemmy")
    tap("Saved")
    asked("asked for saved posts", lambda m, p, b: p.endswith("/post/list"))
    see("A pretend Lemmy post")
    tap("New post")
    tap("Testing")
    write("Title", "Written%son%sa%sphone")
    write("Text (optional)", "Hello")
    adb("input keyevent KEYCODE_BACK")
    time.sleep(1)
    shot("lemmy-write")
    tap("Post")
    asked("sent the post", lambda m, p, b: m == "POST" and p == "/api/v3/post" and b.get("name") == "Written on a phone" and b.get("body") == "Hello" and b.get("community_id") == 5 and "url" not in b)
    see("A pretend comment")


def lemmy_accounts():
    adb(f"am force-stop {PKG}")
    launch()
    tap("Feeds")
    tap("Lemmy")
    tap("Add another account")
    tap("Use this server")
    write("Username or email", "lemother")
    write("Password", "lemmy-pass")
    tap("Sign in")
    see("Signed in as lemother")
    see("Your other accounts")
    shot("lemmy-accounts")
    adb("input keyevent KEYCODE_BACK")
    tap("lemother@", exact=False)
    tap("lemtester@", exact=False)
    tap("Feeds")
    tap("Lemmy")
    see("Signed in as lemtester")
    see("lemother@")


def phone_notifications():
    """A Lemmy reply, an RSS article and a direct message that come in while the app is closed. Last, as it moves the phone's clock."""
    adb(f"am force-stop {PKG}")
    launch()
    tap("Feeds")
    tap("RSS")
    tap("More options for Pretend News")
    tap("Notify me of new articles")
    # Android asks once; after that the setting below needs no permission.
    tap("Allow")
    see("Notifications on")
    adb("input keyevent KEYCODE_BACK")
    tap("You")
    tap("Settings")
    pretend_servers.seen.clear()
    tap("Notify me on this phone", scroll=True)
    asked("noted where Lemmy stands", lambda m, p, b: p.endswith("user/mention"), seconds=60)
    asked("noted where the chats stand", lambda m, p, b: p.endswith("convo.listConvos"))
    time.sleep(3)
    # Closed as Android would: a forced stop would call off the checks too.
    adb("input keyevent KEYCODE_HOME")
    time.sleep(2)
    adb(f"am kill {PKG}")
    pretend_servers.lemmy_replies[32] = "Another pretend answer"
    pretend_servers.ARTICLES.append("The second article")
    pretend_servers.write_to_me("A message while closed")
    adb("settings put global auto_time 0")
    # Past both the 15 minutes between checks and the half hour a feed is left alone.
    adb("date @$(($(date +%s) + 2400))")
    jobs = re.findall(r"JOB #\w+/(\d+): \S+ " + re.escape(PKG) + r"/androidx\.work", adb("dumpsys jobscheduler"))
    print("checks waiting:", jobs, flush=True)
    for job in set(jobs):
        print(adb(f"cmd jobscheduler run -f {PKG} {job}").strip())
    for _ in range(30):
        shade = adb("dumpsys notification --noredact")
        if "Another pretend answer" in shade and "The second article" in shade and "A message while closed" in shade:
            break
        time.sleep(2)
    else:
        fail("no phone notification for a new Lemmy reply, article or message")
    if "A pretend answer to you" in shade or "The first article" in shade:
        fail("something old was announced")
    print("ok: phone notifications for the new reply, article and message only", flush=True)
    adb("cmd statusbar expand-notifications")
    time.sleep(2)
    shot("phone-notification")
    tap("rae@example.com replied to you", exact=False)
    see("One conversation")
    see("Another pretend answer")
    asked("marked it as read", lambda m, p, b: p.endswith("comment/mark_as_read") and b.get("comment_reply_id") == 32)
    adb("cmd statusbar expand-notifications")
    time.sleep(2)
    tap("The second article")
    see("Words inside the")
    adb("cmd statusbar expand-notifications")
    time.sleep(2)
    tap("A message while closed", exact=False)
    see("Write a message")
    see("A message while closed")


def main():
    os.makedirs(OUT, exist_ok=True)
    trust_this_computer()
    pretend_servers.start(8443, "/tmp/smoke.pem", "/tmp/smoke.key")
    print(sh("adb", "install", "-r", "-g", sys.argv[1], timeout=240, ok=True))
    adb("settings put secure show_ime_with_hard_keyboard 0")
    adb("svc power stayon true")
    # Android's own hint about leaving full screen, shown once on a new phone, would cover the app.
    adb("settings put secure immersive_mode_confirmations confirmed")
    # Another app that's slow to answer isn't what's being tested, and its message would cover this one.
    adb("settings put global hide_error_dialogs 1")
    settle()
    failures = []
    # The first two start afresh; the rest carry on from there. One that fails doesn't stop the others.
    for name, walk, afresh in (("Bluesky with an app password", app_password, True), ("Bluesky's own sign-in page", own_page, True),
                               ("Video", video, False), ("Clearing notifications", notifications_clear, False),
                               ("Swiping through videos", videos, False), ("Posting a video", post_video, False),
                               ("Sharing into the app", share, False),
                               ("Writing a thread", thread, False),
                               ("Messages", messages, False),
                               ("RSS", rss, False), ("Lemmy", lemmy, False), ("Everything on one Home", one_home, False),
                               ("A podcast", podcast, False),
                               ("Lemmy in Notifications and Search", lemmy_extras, False),
                               ("Writing on Lemmy", lemmy_write, False),
                               ("Two Lemmy accounts", lemmy_accounts, False),
                               ("Phone notifications", phone_notifications, False)):
        print(f"== {name}", flush=True)
        settle(60)
        sh("adb", "logcat", "-b", "crash", "-c")
        try:
            if afresh:
                adb(f"pm clear {PKG}")
                pretend_servers.seen.clear()
                launch()
                see("Feeds", exact=True)
            walk()
            if crashed():
                fail("something crashed along the way")
        except Failed as e:
            failures.append(f"{name}: {e}")
    if pretend_servers.problems:
        failures.append(f"requests a real server would refuse: {pretend_servers.problems}")
    if failures:
        raise SystemExit("\nNot working:\n" + "\n".join(failures))
    print("\nEverything worked.")


if __name__ == "__main__":
    main()
