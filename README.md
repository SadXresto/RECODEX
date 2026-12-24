# RECODEX 1.0.0

Android reverse engineering studio — Android app + Linux desktop app. Parses APKs statically and offline (manifest, permissions, components, resources, assets, signatures, DEX), reconstructs Java with JADX and Smali with its own DEX engine, and includes a code translator, proto studio and code editor.

## Downloads

https://recodex-download-ar6qha-preview.freebuff.site

- Linux desktop app (standalone folder with its own runtime, 111 MB in 6 parts)
- Android signed release APK (15 MB)
- Full project source zip (Android app, `:desktop` module, `run.sh`, README)

The full RECODEX source tree is currently distributed through the source zip on the download page (131 files, not committed to this repository yet).

## Linux desktop app

```bash
./run.sh                 # start the RECODEX Linux app
./run.sh myapp.apk       # start it with an APK open
./run.sh package         # build the standalone folder at desktop/build/compose/binaries/main/app/RECODEX
```

Or download the standalone build, join the parts and run:

```bash
cat recodex-desktop-linux.zip.part-* > recodex-desktop-linux.zip
unzip recodex-desktop-linux.zip
./RECODEX/bin/RECODEX
```

The Linux app needs a desktop session (X11 or Wayland) and OpenGL (libGL). Building from source needs JDK 17; the Android SDK is not needed for the desktop app.

## Android app

```bash
./run.sh apk             # build debug APK
./run.sh test            # run unit tests
./run.sh release         # build + sign release APK
```

## What the APK analyzer shows

Overview, decoded AndroidManifest.xml, permissions, components, resources, assets, signatures, DEX stats, class search, and a Reconstruct view with Java (JADX), Smali and signatures. Copy or send code to the editor, and export the report as JSON. APKs are never installed or executed.

Use RECODEX only for APKs you own or are allowed to inspect.
