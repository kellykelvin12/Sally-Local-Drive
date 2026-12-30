# Appearance and optional Google Drive connection

In the browser use the Theme and Color menus. On Android open Settings → Appearance. Choose System to follow your device, or Light or Dark. The six accent colors apply to the current browser origin or app installation. Separate family members can choose their own colors on their own devices.

## Google Drive

Skip this if you just want to pair a phone, use the family drive, or back up to the PC. Sally does not require a Google account. This optional connection lets the owner send selected documents to Google from the personal Studio and import edits as separate versions. It does not import an entire Google account or provide remote access to the receiver.

1. Create or select a project in [Google Cloud](https://console.cloud.google.com/) and enable the [Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com).
2. In [Google Auth Platform](https://console.cloud.google.com/auth/branding), set the app name and support email. For personal Gmail select External, then Audience → Test users → Add users and add your own email.
3. Under Data Access, add the scope https://www.googleapis.com/auth/drive.file for files used with this app.
4. Open [Clients](https://console.cloud.google.com/auth/clients), click Create client and select Desktop app. Download the JSON file. Keep this private.
5. In Windows File Explorer enter %USERPROFILE%\.localbackups in the address bar. Save the downloaded file there as google-client.json. Turn on file extensions to check the filename.
6. Click Connect Google on the PC receiver, sign in to the test account and approve access for the current session. Sign in again after restarting the receiver.
7. In the owner's personal Studio select a compatible document, then Export to Google. Use Import Google edits on that original item when ready. The imported version appears under Google edits.

[Google's Drive API setup instructions](https://developers.google.com/workspace/drive/api/quickstart/python) describe the project and client screens. The Sally Windows executable includes Python. Use Sally's file name above and skip Google's sample Python program.
