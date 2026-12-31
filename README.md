# TuneShelf

Personal offline Android music player. Capacitor shell + custom native plugin
(MediaStore library, Media3 ExoPlayer background playback with media session
notification / lock-screen controls).

Key feature: artist tags are split on commas, so an artist page shows every
song that artist appears on — solo or collaboration. `&` / `and` are not
split (duo names like "She & Him" stay intact).

## Build

Push to GitHub, connect the repo in Codemagic, choose `codemagic.yaml`,
start the **TuneShelf Android APK** workflow (free plan, Mac mini M2).
Download `app-debug.apk` from Artifacts and install.

UI lives in `www/index.html`. `preview.html` is the same UI with sample data
for judging the look in a browser (no native playback).
