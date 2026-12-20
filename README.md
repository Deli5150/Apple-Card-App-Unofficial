# AC Wallet (Unofficial)

> **Unofficial.** Not made, endorsed or supported by Apple Inc. or the card's issuing bank. Apple Card is a trademark of Apple Inc.
> This is a personal client that shows the data your own card.apple.com session provides.

## Install
Download the latest `ACWallet-*.apk` from [Releases](../../releases) and open it on your phone (allow installs from your browser/files app when asked).
The app checks this repo for new releases and offers to install them (Account Details → App Updates; betas can be switched off there).

AC Wallet is a Wallet-style Android client for your Apple Card, built with Jetpack Compose.

## Screenshots
<sub>Shown with the app's built-in sample data.</sub>

| Home | Payments calendar | Pay |
|:---:|:---:|:---:|
| <img src="docs/screenshots/home.png" width="250" alt="Home screen"> | <img src="docs/screenshots/payments.png" width="250" alt="Payments calendar"> | <img src="docs/screenshots/pay.png" width="250" alt="Pay screen"> |
| **Monthly installment** | **Balance details** | **Savings** |
| <img src="docs/screenshots/installment.png" width="250" alt="Installment plan"> | <img src="docs/screenshots/balance.png" width="250" alt="Balance details"> | <img src="docs/screenshots/savings.png" width="250" alt="Savings account"> |

## Getting your data in
1. **Sign In & Sync** (••• → Sync, or Account Details): opens card.apple.com inside the app. You sign in on Apple's
   own page; password and 2FA go to Apple. As pages load, the app reads the JSON the site receives (balances,
   transactions, statements, savings) and saves it locally. Visit Payments, Statements and Savings once to sync them.
2. **Export Transactions**: in that same session, card.apple.com → Statements → Export Transactions (CSV) is imported automatically.
   You can also import a CSV you downloaded elsewhere from Account Details.
3. Until then the app shows sample data.

Payments, autopay, savings transfers and PDF statements are completed on card.apple.com (the app opens the right
page and pins the amount you picked). card.apple.com has no public API, so the app never submits money movements itself.

If something doesn't show up after syncing, Account Details → Data Inspector shows the raw responses so the
parser in `data/LiveExtractor.kt` can be tuned.

## Build
    JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk

## Releasing
1. Bump `versionCode` (+1) and `versionName` (e.g. `0.1.0-beta.2`, or `0.1.0` for a stable release) in `app/build.gradle.kts`, commit.
2. `scripts/release.sh [notes.md]` builds a signed, minified APK, tags it and publishes a GitHub Release
   (versions containing `beta` are marked pre-release).

Releases are signed with a key kept outside the repo (`~/.android/card-wallet-release.properties`). **Back it up**: the
in-app updater only installs APKs signed with the same key, and Android refuses updates signed with a different one.

## Privacy
Data stays in app-private storage, backups are disabled, release builds block screenshots, and an optional
fingerprint/screen-lock is in Account Details. Not affiliated with Apple or the issuing bank. For personal use only:
don't publish it under Apple's name or marks.
