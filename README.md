# Yoto card copier

A one-page phone tool for copying a Yoto Make Your Own card onto a blank NFC card (NTAG213/215).

Open https://agmcin.github.io/yoto-card-copier/ in Chrome on Android, then:

1. Tap **Read card** and hold the linked Make Your Own card to the phone.
2. Tap **Write to blank card** and hold a blank card to the phone. Repeat for more blanks.

It uses Web NFC, which works only in Chrome on Android. Every record on the original card is copied as-is. No ads, no tracking, nothing leaves the phone.

## Android app

[card-copier.apk](https://github.com/agmcin/yoto-card-copier/releases/download/app/card-copier.apk) (about 20 KB) does the same thing as a tiny app, and also formats brand-new MIFARE Ultralight / NTAG blanks, which a web page can't do. It's built automatically from `android/` by GitHub Actions. Each build is signed with a fresh debug key, so to update, uninstall the old app first.
