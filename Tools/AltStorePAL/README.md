# AltStore PAL

Prepared on 2026-12-28, **nothing submitted yet**. AltStore PAL is Apple's official way outside the App Store, for
users in the EU, Japan and Brazil. Only the version made for Apple goes there (1.55.x: no downloads, nothing to buy).

Before starting, the owner should know:
- AltStore's rules ask for "all necessary intellectual property rights, licenses, and permissions". Seaglass has none
  from Google. AltStore can refuse or remove it, and so can Apple: nothing is to be hidden from either.
- The same Apple account signs the Mac app and TestFlight. If Apple closed it, those would stop too.

## Steps

Owner = only the account's owner can do it. A build uploaded as "internal testers only" can't be submitted.

1. **Owner** (Account Holder). https://developer.apple.com/account: accept the current Apple Developer Program License Agreement; since
   October 2026 its Attachment 14 has the EU's terms, with no separate addendum.
2. **Owner.** Get the marketplace token. The Developer ID is in App Store Connect, "Edit Profile". Run it on your own computer:
   the email goes to AltStore, and the token is a secret, never for the repository or a chat.
   ```
   curl -H "Content-Type: application/json" -X POST --data '{"developerID":"YOUR_ID","email":"YOUR_EMAIL"}' https://api.altstore.io/register
   ```
3. **Owner.** App Store Connect > Users and Access > Integrations > Marketplace > "+": paste the token, choose Seaglass, and
   "Yes, send notifications" (AltStore then processes each build by itself).
4. **Owner.** Apps > Seaglass > the version in the sidebar (its number must be the build's, 1.55.x). Build: the 1.55.x one, never 1.53.x. App Review
   Information > Review Type > Edit > **Notarization** > Save, for each version. Fill in the texts (`Tools/TestFlight/REVIEW.md` has
   the review's), then Add for Review and Submit to App Review.
5. Once approved, take the package's ID (ADP ID) and ask AltStore for it: `curl https://api.altstore.io/adps/ADP_ID`. While there
   is no `downloadURL` it is still being processed. Without notifications, first `POST` `{"adpID":"ADP_ID"}` to `/adps`.
6. Unpack it in a folder of its own and run `source.py` (its header has the command), with the `Info.plist` and the
   entitlements of the very build Apple approved. Never edit the package's files.
7. Make a GitHub release `pal-vX.Y.Z`, **not Latest**, with the files it prints; then commit `altstore-pal-source.json` to `main`.
   Its address is `https://raw.githubusercontent.com/Foglio24/onda/main/altstore-pal-source.json`.
8. Try it on an iPhone in one of those places before telling anyone. To be in AltStore's own list: `POST` `{"source":"ADDRESS"}`
   to `https://api.altstore.io/federate`.
9. Then README.md and `site/install/iphone.html`, which say that Seaglass isn't on AltStore PAL.

An app installed from there is another app than AltStore Classic's: the library comes with the Seaglass account, downloads don't.

Read on 2026-12-28: https://faq.altstore.io/developers/distribute-with-altstore-pal, /rest-api, /make-a-source and /app-guidelines.
