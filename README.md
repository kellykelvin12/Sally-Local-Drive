# Sally Local Drive setup

Back up photos, videos and files from Android to a folder on your Windows PC. You can browse and restore them from the phone while the PC is running.

**[Download Windows EXE](https://github.com/kellykelvin12/Sally-Local-Drive/releases/latest/download/Sally-Local-Drive.exe)** · **[Download Android APK](https://github.com/kellykelvin12/Sally-Local-Drive/releases/latest/download/Sally-Local-Drive.apk)** · [SHA-256 checksums](https://github.com/kellykelvin12/Sally-Local-Drive/releases/latest/download/SHA256SUMS.txt)

The Windows receiver is unsigned. The Android app is a debug build. Download the two files above to get started.

**Updating from 1.0?** Close the old receiver after transfers finish, replace the EXE and install the new APK over the previous app. Update both devices for backup ticks, file navigation and Trash. The Phone tab optionally requests shared storage access. Automatic uploads are still limited to folders you select. [Playback, multi-select and recovery](STUDIO.md#phone-files-playback-and-batch-actions)

**For a first backup, complete steps 1–4.** You do not need Python, Android Studio, a Google account or a VPN. If you clicked **Connect Google** and saw a message about a JSON file, close the message and continue with step 1.

## 1. Start the Windows receiver

1. Connect the PC and phone to the same trusted home network. The PC can use Ethernet. Connect Android to Wi-Fi.
2. On 64-bit Windows, open **Sally Local Drive** from Start if installed. Otherwise, keep **Sally-Local-Drive.exe** in a permanent folder and double-click it. Run one copy at a time.
3. On first launch choose a private folder with enough free space, such as `D:\Sally Backups`. The receiver remembers it. If you already have backups, keep their existing destination. Choosing a different folder does not move old backups.
4. When prompted, create the owner account. Use 2–31 lowercase letters, digits, underscores or hyphens, starting with a letter or digit. Choose a unique password of at least 10 characters.
5. If Windows asks about network access, allow it on your trusted private network. Wait for **Receiving backups on this PC**. Enable **Start minimized when I sign in to Windows** if you want automatic startup.

Keep the PC awake and the backup drive attached. **Minimize the receiver to keep it running.** Closing the window stops transfers.

## 2. Install Android and pair the phone

1. Transfer **Sally-Local-Drive.apk** to the phone and tap it to install. If Android asks, allow installation from the app opening this trusted APK, then turn that permission off afterward. For an update, install over the existing app to keep settings and offline copies.
2. On the PC, find **PC address for Android**. If several addresses appear, run `ipconfig` in Windows Terminal and use the IPv4 address under your connected Wi-Fi or Ethernet adapter. For example, enter `192.168.1.20` without `https://` or a port. Use your own PC address.
3. On the PC, click **New code**. On Android, open **Backup**, enter the PC address and six-character code, then tap **Pair device**. Allow local network access if asked.
4. Compare the eight-character PC check on your phone with **Owner account and PC check** on Windows. Confirm only if they match. Look for **Signed in as** on the phone.

| What you see | How to use it |
| --- | --- |
| Six-character code | Type it on the phone. It expires after five minutes and works once. |
| Eight-character PC check | Compare the two screens. You do not type it. |
| Username and password | Use these for browser sign-in. Keep the owner password private. |

## 3. Make a small test backup

1. In **Backup → + Add folder**, choose a small folder containing a photo or document. Tap **Use this folder** and approve access.
2. Tap **Enable and back up now**. Wait for the phone to report the result.
3. On Windows, click **Open folder**. Find the test file and open it to confirm it copied correctly.
4. To add more folders, tap **Pause and edit settings**, add folders such as Pictures or Documents, then enable backups again.

Android schedules backups roughly every six hours. Timing depends on Android and connectivity. Use **Back up now** after the PC has been offline. Deleting a phone file leaves its PC copy intact. Only files available locally to Android can be copied.

## 4. Test a restore

Open **Gallery** or **Files** on Android. Tap **Select**, choose files or whole folders, then tap **Restore**. Choose a new phone folder outside your backup sources to avoid uploading the restored copies again. Keep the app open until it finishes and open one restored file to verify it.

On a replacement phone, pair with the same account and restore first. You can browse without enabling automatic backup. Keep an independent copy of important files.

## Optional setup

- **Browser and family accounts.** Click **Open browser** on Windows or use the receiver's HTTPS address ending in `:8766` on your home network. Compare the browser certificate's SHA-256 fingerprint with **Certificate** on the PC before entering credentials. Stop if they differ. Sign in as owner and open **Family → Add family member**. Each member signs in separately and uses **Family → New pairing code** for their phone. Keep personal files out of the shared Family drive. [Family guide](FAMILY.md)
- **Mobile data away from home.** Pair at home first. Connect both devices to the same private Tailscale network. In Android **Settings → Away from home**, enter the PC's Tailscale IPv4 address, optionally allow mobile data and tap **Save and test connection**. Data charges may apply. Keep ports 8765 and 8766 off the public internet. [Remote access guide](AWAY.md)
- **Google Drive.** The owner can export selected documents and import edited versions. To connect, enable the Drive API in a Google Cloud project, configure consent, create a Desktop app OAuth client and save the downloaded JSON as `%USERPROFILE%\.localbackups\google-client.json`. Click **Connect Google** and approve sign-in. Keep the JSON private. [Step-by-step Google setup](SETUP.md)
- **Appearance.** On Android open **Settings → Appearance**. In the browser use **Theme** and **Color**. Choose System, Light or Dark and one of six accent colors. Settings are saved separately on each device or browser.
- **Photos and documents.** After photo indexing finishes, refresh Gallery and tap an unnamed face to label it. Check matches before naming groups. Studio includes editing, sharing, scanning and offline tools. [Studio guide](STUDIO.md)

## Troubleshooting

| Problem | What to try |
| --- | --- |
| Phone cannot find the PC | Verify the active adapter address, avoid guest Wi-Fi, and check that the receiver is open. Allow the receiver through Windows Firewall on the private network. Android uses TCP 8765. |
| Code expired or already used | Generate a fresh code for the correct account. Never share screenshots of active codes. |
| PC address or account changed | Tap **Pause and edit settings** if active, then **Switch account or PC**. Pair again and check the selected folders. |
| Transfer interrupted | Reconnect the backup disk under the same letter, check free space and retry. A restore can resume if Android still has its partial copy. |
| Connect Google asks for a file | Skip Google for normal backup. For Google export, check the exact filename, including the extension, and follow the [Google guide](SETUP.md). |

## Keep your library safe

Back up both the destination folder and the private Windows folder `%USERPROFILE%\.localbackups`. The latter holds accounts, device credentials, settings and file catalogs. Avoid moving or renaming backed-up files manually. Never distribute the private settings folder with the app. The current Windows EXE is unsigned and the Android APK is a debug build.

## For developers

The source project includes `Build-Windows.ps1` for PyInstaller packaging and `Start-Backups.cmd` for running the Python receiver. They share the saved destination with the EXE. Stop the existing receiver before starting another. See the [capability map](ROADMAP.md) for current limits.

### Building locally

- Android: Open the repository in Android Studio with Android SDK 37 and run `gradlew.bat :app:assembleDebug` from the project root. The APK is under `app/build/outputs/apk/debug/`. A local build uses your own signing key.
- Windows: Use 64-bit Python 3.12 in a virtual environment and run `python -m pip install -r requirements.txt`. Install Tesseract with English data in its default Program Files folder. Put FFmpeg on PATH with its LICENSE in the parent of its bin directory. Run `.\Build-Windows.ps1` in PowerShell.
- Tests: Run `python desktop_receiver.py --self-test`. For the separate browser layout test, run `python -m playwright install chromium` followed by `python test_appearance.py`.
