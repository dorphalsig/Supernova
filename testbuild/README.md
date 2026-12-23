# Suprnova test app

A measuring tool for the open points of the design (ENB-1). It is not the product.

## Build and test

    ./gradlew :probe:test :app:assembleRelease

It needs the Android SDK with platform 37.1. Without `-PtestKeystore=<file>` the APK is signed with the local debug key.

- `probe/`: provider requests, catalog, search, pictures, guide and report. Plain Kotlin, tested on a computer.
- `app/`: screens, playback and device facts.
- `fake-server/server.py`: a made-up XC provider with one connection, for the emulator.

## Install on the TV

1. Get `suprnova-test.apk` onto the TV. Either copy it to a USB stick and open it with a file manager on the TV,
   or install the app "Send files to TV" on the TV and the phone and send the file.
2. When Android asks, allow that file manager to install unknown apps.
3. Open "Suprnova Test".

With a computer instead: turn on developer options and USB debugging on the TV, then run
`adb connect <TV address>` and `adb install suprnova-test.apk`.

## Run

1. Type the server address, user name and password. Choose "Save".
2. Stop watching on this login on every device.
3. Choose "Run everything". Leave the TV on for about 35 minutes. About 5 of them time several catalog requests at once.
4. Then choose "Listen test" and answer for each sound format whether you hear sound.
5. If possible, choose "Only device and catalog" again a day later. It shows whether the provider keeps its IDs.

## Send the report

Choose "Show the report". The screen shows an address like `http://192.168.1.20:8765`. Open it in a browser on a
phone or computer in the same Wi-Fi, then copy the text or save the page. On Android 10 and later a copy is also in
the TV's Downloads folder.

The report holds counts, times, codes, the TV model and the short tags before names such as "DE". It holds no login,
server address, stream address or title. Read it before you send it.

Remove the login with "Delete the login from this device", or uninstall the app.
