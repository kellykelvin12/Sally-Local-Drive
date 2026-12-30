# Sally Local Drive · Studio guide

## Start here

Open **Sally Local Drive** from the Windows Start menu, select a private folder the first time, then pair your phone in **Backup**. Install the updated Android app over the existing version to preserve settings. Your PC should stay awake and reachable on your trusted network.

Android **Gallery** and **Files** access the PC directly. **Studio** and **Scan / add** run inside Android using your paired account. See [Family setup](FAMILY.md) for account creation, shared drives and optional online tools. In the desktop browser use **Studio** in the top navigation.

## Photos and files

- Use the star in a file’s details, assign an album, then filter Favorites or Albums in the app. A file can have one album label. Use tags for additional categories.
- **Offline** keeps a separate copy inside the phone app. Open Offline even without the PC. Text, CSV and Markdown files below 200 KB can be edited there. Share exports a copy to another app. Offline text edits can sync back to the PC as new versions. Uninstalling the Android app also removes private offline copies. Restore to a normal phone folder for a lasting copy.
- **Studio → Add** creates notes, folders and document scans or uploads files. Nested folder names use a forward slash. Folders appear on disk after their first file. Browser uploads are intended for batches under 150 MB. Original bytes are retained by default. Storage saver converts supported photos into smaller JPEGs and can remove metadata. Android automatic backups retain originals.
- **Archive** hides items in Studio and Android while keeping their originals available through the browser Files page. This is an organizational filter, not a security control.
- **Versions** links earlier copies and edited derivatives. Restore downloads a version. The copy tool can use a different folder or name. For safety, Studio does not delete PC originals.
- **Office editing** exposes the first 250 compatible literal text fields or numeric cells in smaller DOCX, XLSX and PPTX packages. Shared strings affect multiple cells. Review the saved version in your regular office app. The original stays untouched. There is no live coauthoring, formula editor or Google Workspace connection.

## Search and editing

- The PC indexes supported images, text, Office files and text-bearing PDFs in the background. Allow time on large libraries. Refresh the gallery after indexing. Android searches an excerpt. Studio searches longer extracts. OCR is English. Existing scanned PDFs without a text layer may need rescanning.
- Search for a name, a year, a label or a phrase such as “show me photos of dogs in 2025”. Studio matches keywords. Key passages are extracted from the file. This is not a conversational AI service.
- Places shows stored GPS coordinates. Add a place name to the tags to search by name. Only photos with GPS metadata are detected automatically. Object suggestions and face groups can be inaccurate. Pets are categorized by type, not individual identity. Studio displays detected contacts as text.
- Open **Photo editor** to adjust color, contrast and brightness, rotate, crop, posterize, sharpen or erase a small rectangle with nearby pixels. Commands use the listed words. Studio saves a JPEG copy. These tools are local filters and inpainting, not generative reconstruction.
- **Stacks** groups photos with matching coarse image fingerprints. **Memories** shows the current month across years. **Recap** offers a year filter. Select up to 24 photos on one page and choose **Create** to make a collage, GIF or silent highlight video.

## Sharing and automation

1. Select items and expand **Share**. For a live folder or album, fill its exact name in Organize and select that scope in Share.
2. Pick view, comment or edit and set an expiry. View includes downloads. Comment and edit also show existing comments. Edit supports saving new text, Markdown and CSV versions. Guest display names are self-reported.
3. Give only the guest link to your recipient. For another device, replace 127.0.0.1 with the LAN address of the PC. Anyone on the network with that link has its permissions. A live album or folder includes future additions, including matches from rules.
4. Use **Links → Revoke** to stop further access. This cannot retract previously downloaded copies. Never share the pairing code or password with guests.
5. **Rules** assigns unassigned items to an album by filename, object label, named face or recognized text. Rules run in creation order. Stopping a rule leaves past assignments in place.
6. The optional JSON feed on a link lists only its shared files for local automation clients. The owner can also configure a Zapier webhook.

## Privacy and limits

Folder choices, identities, face features, OCR results, link permissions, comments and tags remain on the PC in the per-user .localbackups directory. Protect this folder with the same care as the files. Choose a private, dedicated destination. Keep both ports on trusted networks only. This is an unsigned local build, not a hosted cloud service. Keep another verified backup.

## Phone files, playback and batch actions

- **Phone** browses shared storage, including files outside your backup folders. On Android 11 and later, allow all-files access if you want this view. You can leave it disabled and still back up selected folders. Android restricts some folders even with permission.
- A colored tick means matching file contents were found in the connected personal PC library. A circle means no match, and a question mark means the status is unknown. Refresh after a backup. Status checks use the PC catalog and do not re-read the PC disk for corruption.
- **Play** checks the original phone file, saved offline copies and the preview cache. If no matching copy is accessible, the app asks before downloading. Use **Phone** or **Offline** to browse when the PC is unavailable. Media support depends on Android codecs.
- In Gallery or Files, long-press a file or folder and tap additional items. Use date headings to select groups. Scroll the actions sideways for Restore, Copy, Make offline, Favorite or Delete. **Trash** recovers PC backups. Keeping an original in a scheduled phone folder can cause it to upload again.
- In Phone, long-press a file, select others and choose Copy or Delete. Phone Trash is inside the original folder. Open it, select files and tap Recover. Trash still uses storage.
- In the browser, check individual items, Shift-click a range, or choose Select page. Download ZIP saves a local copy of the selection. Use Back to return to the list, or Previous and Next to move between files. The keyboard shortcuts are the left and right arrow keys.
- Backup displays estimated time remaining and finish time after transfers begin. Estimates can change as already backed-up files are skipped or the connection speed changes.
