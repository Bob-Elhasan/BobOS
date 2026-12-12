# Google Drive sync setup

BobbyWriter syncs through the hidden **app data folder** of your own Google Drive (`drive.appdata` scope). The app can only see files it created there; it cannot read the rest of your Drive. Each page, folder and notebook is one small JSON file, and each recording, image or imported PDF is one file of its own.

Sync needs a Google Cloud OAuth client ID that you create once. It is not a secret: it is pasted into Settings on each device and stays in that device's local storage.

## 1. Create the Google Cloud project

1. Open https://console.cloud.google.com and create a project (for example "BobbyWriter").
2. APIs and Services, Library: enable **Google Drive API**.
3. APIs and Services, OAuth consent screen: user type External, app name BobbyWriter, your email as support and developer contact. Add the scope `https://www.googleapis.com/auth/drive.appdata`. Add your own Google account under **Test users** (while the app is in Testing mode only test users can sign in).

## 2. Client for the web app (PWA)

APIs and Services, Credentials, Create credentials, OAuth client ID:

- Application type: **Web application**.
- Authorized JavaScript origins: every address you open the PWA from, for example `https://<your-user>.github.io` and `http://localhost:5173` for development.
- No redirect URI is needed (the popup token flow is used).

Paste its client ID into Settings, OAuth client ID, in the browser version.

## 3. Client for the Android APK

Google only allows the app's custom redirect (`com.bobbywriter.app:/oauth2redirect`) on **iOS**-type clients, and the APK does not use Google Play services (so it works on Huawei). Create a second OAuth client ID:

- Application type: **iOS**.
- Bundle ID: `com.bobbywriter.app`.

Paste that client ID into Settings in the APK. Sign-in opens the system browser and comes back to the app.

## How sync behaves

- **Sync now** pushes local changes and pulls remote ones. For each item the newer `updatedAt` wins; a deletion wins a tie.
- **Auto sync** (Settings checkbox) runs every 5 minutes and when the app goes to the background. In the browser Google gives a one-hour sign-in with no refresh, so after an hour auto sync waits until you press Sync now again. The APK keeps a refresh token and stays signed in.
- **Encryption passphrase** (optional): content is encrypted on the device (AES-GCM, key from PBKDF2) before upload. Every device must use the same passphrase. A lost passphrase means the Drive copy cannot be read; the local copy on each device is unaffected.
- **Backup file**: Settings, Export backup writes one JSON file with every page and attachment. Import merges it with the same newer-wins rule. It works with no Google account at all.
