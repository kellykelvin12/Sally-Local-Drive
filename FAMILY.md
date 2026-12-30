# Sally Local Drive · Family setup

[Optional mobile data and remote access](AWAY.md)

## First run after updating

1. Close the old receiver after any transfers finish. Start **Sally Local Drive** on the PC. It remembers the destination. Create your **owner** username and a password of at least 10 characters on the PC. The owner sees the existing library. No password or family account is preset.
2. Sign in at the receiver’s HTTPS address on port 8766. Compare the self-signed certificate’s SHA-256 fingerprint with **Certificate** in the PC window before entering a password. The browser uses usernames and passwords now.
3. Open **Family** to create accounts. Each member gets a personal folder under Sally Family/Member-username. The owner can set personal storage allowances in GiB when adding a member, reset passwords and disable access. A limit of zero means available disk space. These allowances are local and approximate during simultaneous transfers.
4. For your phone, choose **New code** on the PC. Other members sign in through the browser and choose **Family → New pairing code**. Codes are six characters, single-use and valid for five minutes. Generating a new code replaces the previous one for that account.
5. Update Android and go to **Backup**. Enter the PC IPv4 address and the six characters. The app displays a PC check. Only confirm if the eight characters match the value on the PC or Family page. This check does not need to be typed. Approve local network access when asked.
6. Older app pairings must be renewed once. Check your source folders and press **Enable and back up now** to resume scheduling. Each device remembers its account. To disconnect all devices use **Family → Disconnect all my devices**. Disabling a member revokes the account, but downloaded files remain on their devices.

## Personal and shared libraries

- Automatic phone backups go to the personal library. Choose **Studio → Family drive** to see shared files. Select items in your personal drive and choose **Actions → Copy to shared family drive**. Every enabled member has editing access to this household space. All members can see the directory of names. The receiver PC’s Windows user can read the underlying folders. These are separate app accounts, not encrypted vaults.
- Keep private files out of shared folders. Existing independent guest links must be revoked separately. Links to shared material remain active until revoked or expired. For local sharing, use the PC’s LAN address instead of 127.0.0.1.
- To schedule a separate Windows source folder, click **PC backup**. Choose a source outside the backup destination. It checks every 15 minutes and keeps copies under PC backups. Click again to stop it. To use a source on the same drive as the destination, choose a dedicated destination subfolder, not the entire drive.
- Interrupted Android uploads keep a partial file under .sally-incoming and resume on the next attempt. Don't move that folder during transfers. If the source is deleted before retrying, partial files may remain. Retry a restore to resume from the Android cache when available.
- Enable **Start minimized when I sign in to Windows** for automatic startup. The app has to be running and reachable for network features. Minimize the window rather than closing it.

## Android Studio tools

The **Studio** button in Sally Local Drive opens a native Android screen. No external browser, WebView or second login is needed for these tools. Use **Scan / add** for camera scanning, manual file uploads, notes, folders and smaller photo copies. The photo editor, favorite and album actions, named pet examples, tags, versions, Office fields, comments, automation rules and shared links use your paired PC. Play a downloaded video in Studio and set the two trim handles to save a clip. The PC transcodes it to MP4. The source remains untouched.

**Offline** text edits are queued for an allowed network and saved as new versions under Offline edits. Retain the local file until sync succeeds. Previously unscoped offline data from an older build is not assigned automatically to new accounts. Restore a new copy after pairing. Shared text drafts in Studio sync every few seconds. If someone else edits the same draft, load their changes or save a separate version. Edits on separate lines can merge when the line count stays the same. Overlapping changes require review.

**Places** uses an offline GeoNames city list for approximate nearest-city matches on newly indexed photos with GPS coordinates. Results may be imprecise, especially outside cities. Pet matching compares whole-image features with named examples. Check suggestions manually. Stacks, memories and recap are selection aids. Highlights use up to 24 photos. Originals and saved edits are separate.

## Optional online features

All services below are off unless configured. No cloud credentials are included. Restart the receiver after changing environment variables. Only the owner’s personal Studio can trigger external actions.

- **Google Workspace**. Put a Google desktop OAuth client configuration in %USERPROFILE%\.localbackups\google-client.json and enable Drive API for that project. Choose **Connect Google** in the PC window. After consent, **Export to Google** creates an independent document, sheet or presentation for compatible files up to 5 MB. Follow the returned link to collaborate on Google. Choose **Import Google edits** on the original exported file to save a separate version in Google edits. Imports are limited to 10 MB. Re-export creates a new Google copy and updates the link. Transfers are manual.
- **Gemini**. Configure SALLY_GEMINI_KEY on the PC. Optional SALLY_TEXT_MODEL and SALLY_IMAGE_MODEL override the model IDs. Ask, web lookup and generative editing send a photo preview or extracted text and the prompt to Google when selected. Generated images are saved under Edits. Model availability and charges depend on your account.
- **Zapier**. Configure SALLY_ZAPIER_HOOK with your HTTPS Catch Hook. The Zapier button sends the selected file name, type and size. There is no automatic outbound file transfer.
- **Remote sharing**. By default links only work on the local network. Setting SALLY_GUEST_RELAY=1 enables an additional guest-only loopback endpoint at 127.0.0.1:8767. Only a trusted, separately managed HTTPS reverse proxy or tunnel should reach this endpoint. No hostname, public tunnel, certificate or internet exposure is provisioned. Never publish the account or pairing ports. Link holders have the permissions granted to that link.

## Storage and maintenance

Keep the private .localbackups folder in the Windows profile with its credentials, accounts database, catalog databases and receiver identities. Also back up the original files. Avoid editing the catalog directly. Use a trusted local network. The Windows EXE is unsigned. The Android APK is a debug build.

For developers, Build-Windows.ps1 packages the desktop application and local models. The standalone EXE accepts --self-test for isolated testing. GeoNames geographic data is credited to [GeoNames](https://www.geonames.org/) under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Automatic year in review

In Studio, choose Recap, enter a year and choose **Create automatic year in review**. The receiver samples up to 24 distinct visible photos in date order, favoring favorites within each interval, and saves a silent highlight video in Creations. To have Windows generate the previous year's recap for the owner automatically, set the user environment variable SALLY_ANNUAL_RECAP to 1 and restart the receiver. It checks on launch and daily. The first successful result is recorded once per year. Run the manual option again to include late uploads.
