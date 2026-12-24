# RECODEX — Android Reverse Engineering & Code Translation Studio

**Understand. Decompile. Translate. Rebuild.**

RECODEX is a real developer tool for Android reverse engineering, shipped as an Android app and a Linux desktop app, built with Kotlin, Jetpack Compose and Material 3. It statically analyzes APKs that you own or are allowed to inspect, reconstructs Java with JADX and Smali with its own DEX disassembler, works with Protocol Buffers, translates a documented subset of code between five languages, and includes a multi-tab code editor. The Linux desktop app (`:desktop`, Compose Desktop) reuses the same pure-Kotlin core parsers and runs fully offline on the JVM.

- **No INTERNET permission.** No uploads. All parsing, reconstruction, translation, proto decoding and code generation run on the device.
- **No fake features.** Every button does the work it describes. Features that are not built are labelled **Planned** in the UI.
- **Imported APKs are never installed or executed.** They are read as ZIP data only.
- **Originals and generated files stay separate.** Reconstructed code is always labelled reconstructed, never original. Translations are labelled unverified; RECODEX never claims a translation is correct without compiling and testing it.

---

## 1. Milestones delivered

| Milestone | Status | What is in this build |
|---|---|---|
| **M1 Foundation, navigation, dark theme, file import** | Done | Single `:app` module, Compose + Material 3, dark graphite / navy / electric blue / cyan theme, JetBrains Mono, responsive phone bottom bar + tablet navigation rail, SAF import/export, Room project storage, Settings, Projects |
| **M2 APK parsing, manifest, permissions, resources, assets, signatures, DEX list** | Done | Own binary XML decoder, own `resources.arsc` parser (custom replacement; Apktool resource decoding is Planned), manifest analyzer, built-in permission danger table, assets and native library listing, APK Signature Scheme v1/v2/v3 inspector with certificate details, DEX headers and class index; runs in a WorkManager worker with progress, cancellation and low-RAM caps |
| **M3 Smali viewer, Java reconstruction, class/method navigation, search, report export** | Done | Own DEX parser + Smali disassembler; Java reconstruction with JADX 1.4.7 fully on device; class search, class → Java/Smali viewer, JADX method list, JSON report export, "Save to Code Editor" |
| **M4 Proto Studio** | Done | Hand-written `.proto` parser (proto2/proto3, messages, nested types, enums, oneof, maps, services, RPC streaming); schema inspector; custom DTO code generator (not official protoc) for Kotlin, Java, C++, Python, Go, C#, JavaScript, TypeScript; real binary decoding with protobuf-java `DynamicMessage` |
| **M5 Translator engine** | Done (subset) | Language detection + subset translation between Kotlin, Java, C++, Python and JavaScript using RECODEX's own parsers (Tree-sitter parsing is Planned); unsupported features are skipped and listed instead of guessed |
| **M6 Code editor, export, automated tests** | Done | Editor with tabs, folding, line numbers, find & replace, read-only originals/reconstructed documents, editable generated documents, "Duplicate to edit", language picker, save/export/copy; project export; 50 unit tests |
| **M7 Performance, security, signed release** | Done | Background worker with progress, cancellation, OOM handling, low-RAM mode; privacy-preserving manifest (no INTERNET); release APK built and signed with `apksigner` |
| **M8 Linux desktop app** | Done | `:desktop` module in Compose Desktop 1.7.3 with Material 3 dark theme: Home, APK Analyzer (Overview, Manifest, Permissions, Components, Resources, Assets, Signatures, DEX & Classes, Reconstruct), Java (JADX) / Smali / Signatures viewer with copy and send-to-editor, Code Translator, Proto Studio, Code Editor with open/save, Projects scan and recent APKs, Settings, JSON report export. `./run.sh` starts the Linux app; `./run.sh app.apk` opens an APK directly |

Not built in this release and marked **Planned** in the Android app: Apktool resource decoding, official protoc code generation, Tree-sitter source parsing, Windows desktop UI, automatic update checks, AI assistance. The Linux desktop app is built (M8). Custom replacements ship for resource decoding (own `resources.arsc` parser) and proto code generation (own DTO scaffold generator). See [Limitations](#8-limitations-and-planned-features).

---

## 2. Project structure

```
RECODEX/
├── desktop/                             # Linux desktop app (Compose Desktop, reuses core/ parsers)
│   ├── build.gradle.kts                 # Compose Desktop config, JADX + protobuf deps, packaging modules
│   └── src/main/kotlin/com/recodex/studio/desktop/
│       ├── DesktopApp.kt                # App state, dark theme, navigation rail, window entry
│       ├── ApkSession.kt                # Open/analyze state, class selection, Java/Smali/Signatures loading
│       ├── AnalyzerScreen.kt            # Full APK analyzer tabs and Reconstruct viewer
│       ├── DashboardScreen.kt, EditorScreen.kt, ProjectsScreen.kt, TranslatorScreen.kt, ProtoScreen.kt, SettingsScreen.kt
│       └── Ui.kt                        # Palette, file dialogs, panels, monospace code viewer
├── run.sh                               # Helper: ./run.sh starts the Linux app; apk/test/release/package modes
├── app/
│   ├── build.gradle.kts                 # Android app config, dependencies (Compose, Room, WorkManager, JADX, protobuf)
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml      # No INTERNET permission; single exported launcher activity
│       │   ├── java/com/recodex/studio/
│       │   │   ├── RecodexApplication.kt      # Application: database + repository singletons
│       │   │   ├── MainActivity.kt            # Compose entry point
│       │   │   ├── core/                      # Pure-Kotlin engines (unit-testable, no UI dependencies)
│       │   │   │   ├── apk/                   # BinaryReader, BinaryXmlParser, ResourceTable, ManifestAnalyzer, SignatureInspector, ApkAnalyzer, models
│       │   │   │   ├── dex/                   # DexParser, OpcodeTable, SmaliDisassembler, models
│       │   │   │   ├── decompile/             # ApkSourceService (Smali via own engine, Java via JADX on device)
│       │   │   │   ├── proto/                 # ProtoParser, ProtoDescriptors (descriptor builder + DynamicMessage decode + HexInput), ProtoCodeGen (8 targets), models
│       │   │   │   └── translate/             # TranslateModels (IR), ExprSupport, BraceParser, PythonParser, CodeRenderer, TranslationEngine
│       │   │   ├── data/                      # Room: Entities, Daos, RecodexDatabase, RecodexRepository, SafeNames
│       │   │   ├── worker/                    # ApkAnalysisWorker (CoroutineWorker)
│       │   │   └── ui/
│       │   │       ├── theme/                 # Color, Type (JetBrains Mono), Theme
│       │   │       ├── Components.kt          # Shared cards, banners, pills, picker, code block, SAF text exporter
│       │   │       ├── WorkspaceViewModel.kt  # Shared state + imports/exports/settings/project actions
│       │   │       ├── RecodexApp.kt          # NavHost shell: bottom bar on phones, navigation rail on tablets
│       │   │       └── screens/               # Dashboard, Analyzer, Translator, ProtoStudio, Editor, Projects, Settings
│       │   └── res/                           # strings, colors, theme, launcher vector, JetBrains Mono fonts, backup rules
│       └── test/
│           ├── java/com/recodex/studio/       # 50 unit tests (see section 7)
│           └── resources/fixtures/            # sample-signed.apk, sample-unsigned.apk, addressbook.proto
├── dist/
│   └── recodex-1.0.0-release.apk        # Signed release APK built in this workspace (see section 5 for keys)
├── gradle/wrapper/                      # Gradle 8.9 wrapper
├── build.gradle.kts                     # Plugin versions (AGP 8.7.3, Kotlin 2.0.21, KSP, serialization)
├── settings.gradle.kts                  # `:app` module
├── gradle.properties
└── README.md
```

### Main source files

- **APK engine** (`core/apk`): reads the ZIP without executing anything, decodes `AndroidManifest.xml` (AXML), parses `resources.arsc` strings and values to resolve `@string/...` references, inspects v1/v2/v3 signatures and certificates, lists assets, native libraries, DEX files and classes.
- **DEX engine** (`core/dex`): parses the DEX header, string/type/proto/field/method/class tables and code items; the Smali disassembler decodes Dalvik instructions, branches, switch/array payloads and method headers.
- **Reconstruction** (`core/decompile/ApkSourceService`): Smali comes from RECODEX's own disassembler; Java comes from JADX 1.4.7 (`jadx-core` + `jadx-dex-input`, decompilation mode `AUTO`) loaded on demand and cached in memory. All output is labelled reconstructed.
- **Proto engine** (`core/proto`): parser with line/column errors; descriptor builder into official protobuf-java `FileDescriptor`/`DynamicMessage` for decoding; built-in code generator emitting DTO/model scaffolds per target.
- **Translator** (`core/translate`): tokenizer, brace-language parser (Kotlin/Java/C++/JavaScript), indentation-aware Python parser, shared statement/expression IR, and renderers for five targets. Unsupported syntax is skipped and reported; type/operator caveats are emitted as notes.
- **Storage** (`data`): Room database (`recodex.db`) with projects, analyses, translations and code files; `RecodexRepository` owns app-private directories:
  - `files/imports/` — copied originals (APK, `.proto`, source, binary), never modified
  - `files/generated/project_<id>/` — generated proto files (separate from originals)
  - `files/reports/project_<id>.json` — APK analysis reports
  - Temporary copies use `.part`; report writes use `.tmp` and rename.

---

## 3. Linux build setup

Requirements: Linux with a terminal, internet access for the first Gradle dependency download, and `unzip`/`curl`.

### Step 1 — Install JDK 17

Install a JDK 17 distribution (for example Temurin 17 or your distribution's `openjdk-17-jdk`). Verify:

```bash
java -version    # must report 17.x
```

### Step 2 — Install Android SDK command-line tools

1. Download the "Command line tools only" package for Linux from the Android developer site.
2. Unzip it so that `sdkmanager` is at `$HOME/android-sdk/cmdline-tools/latest/bin/sdkmanager`.
3. Install SDK packages and accept licenses:

```bash
export ANDROID_HOME="$HOME/android-sdk"
export JAVA_HOME=/path/to/jdk17
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$JAVA_HOME/bin:$PATH"

sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

`apksigner` and `aapt2` end up in `$ANDROID_HOME/build-tools/35.0.0`.

### Step 3 — Point the project at the SDK

Gradle reads `ANDROID_HOME`, or a `local.properties` file in the project root:

```properties
sdk.dir=/home/you/android-sdk
```

`local.properties` is machine-specific and ignored by Git.

### Step 4 — Debug build and install

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export PATH="$JAVA_HOME/bin:$PATH"

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build uses application ID `com.recodex.studio.debug`.

### Step 5 — Unit tests

```bash
./gradlew testDebugUnitTest
```

Reports: `app/build/reports/tests/testDebugUnitTest/index.html`. See section 7 for what is covered.

### Step 6 — Release build and signing

Release lint (`lintVital`) is disabled in `app/build.gradle.kts` so the release build fits small CI/build VMs; run `./gradlew lint` separately if you want lint findings.

Build the unsigned release APK:

```bash
./gradlew assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk
```

Create your own release keystore (never commit it) and sign:

```bash
keytool -genkeypair -v \
  -keystore "$HOME/keystores/recodex-release.jks" -alias recodex \
  -keyalg RSA -keysize 2048 -validity 10000

"$ANDROID_HOME/build-tools/35.0.0/apksigner" sign \
  --ks "$HOME/keystores/recodex-release.jks" \
  --ks-key-alias recodex \
  --out dist/recodex-1.0.0-release.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk

"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs \
  dist/recodex-1.0.0-release.apk
```

For Play Store or production distribution, enable v2/v3 signing (default for `apksigner`) and keep the keystore and passwords offline. The signed APK in `dist/` of this workspace was produced with the same steps using a local development keystore stored outside the project and ignored by Git; build and sign your own key for real distribution.

Install on a device:

```bash
adb install -r dist/recodex-1.0.0-release.apk
```

### Step 7 — Linux desktop app (no Android SDK needed)

Requirements: Linux desktop session (X11 or Wayland), JDK 17, internet access for the first Gradle dependency download. Android SDK is not needed for the desktop app.

```bash
./run.sh                 # build if needed and start the RECODEX desktop app
./run.sh myapp.apk       # start the app with myapp.apk already open
./run.sh package         # build the standalone folder at desktop/build/compose/binaries/main/app/RECODEX
```

After `./run.sh package`, start the standalone build with `desktop/build/compose/binaries/main/app/RECODEX/bin/RECODEX`. The script sets `JAVA_HOME` to `$HOME/tools/jdk17` when the variable is unset; set `JAVA_HOME` to your own JDK 17 path if it lives elsewhere. Other modes: `./run.sh apk` (Android debug APK), `./run.sh test` (unit tests), `./run.sh release` (signed release APK).

What the Linux app does: opens an APK (file dialog or command line argument) and runs the shared static analyzer, then shows the decoded manifest XML, permissions, components, resources, assets, native libraries, signatures and DEX stats. The Reconstruct tab lists every class and shows Java reconstructed with JADX 1.4.7, Smali from the built-in DEX engine, or signatures only; code can be copied or sent to the Code Editor and saved. The report can be exported as JSON. Translator, Proto Studio, Projects (recent APKs and folder scan) and Settings are included.

---

## 4. Using the app

RECODEX has seven screens, reachable from the phone bottom bar or the tablet navigation rail.

- **Dashboard** — recent projects, recent analyses, recent translations, storage usage, available tools (Ready / Planned), quick actions.
- **APK Analyzer** — import an `.apk` via the system file picker; analysis runs in the background with live progress, stage text and Cancel. Tabs: Overview, Manifest, Permissions, Components, Resources (filterable), Assets, Signatures, DEX & Classes (searchable), Reconstruct (Java via JADX / Smali via RECODEX). Export the JSON report; save reconstructed source to the editor.
- **Code Translator** — pick source (Auto-detect or manual) and target language; type, paste, import a source file, or load the sample. Output includes unsupported features, review notes and buttons: Copy, Export, Save history, Open in Editor, Use output as source. Supported subset and known limitations are shown in the app.
- **Proto Studio** — edit, parse or import `.proto`; inspect messages, fields, maps, enums, oneofs, services and RPC streaming; generate DTO code for 8 targets (copy, export, save under the project's generated directory, save to editor); decode binary protobuf from hex or an imported binary file with a selected message type.
- **Code Editor** — open saved documents, create new files, switch language. Editable generated documents support line numbers, find & replace, fold markers (tap a fold arrow to fold; folded view is read-only until Unfold all), save, copy and export. Original/reconstructed documents are read-only and can be duplicated into a separate editable copy. Dirty tabs ask before closing.
- **Projects** — all APK and proto projects, status, size, timestamps; Open, Rename, Delete (with confirmation), Retry/Cancel for APK jobs.
- **Settings** — Low-RAM mode, storage breakdown, Clear generated files (confirmation), Clean temporary files (confirmation), privacy rules, engine versions, Planned features.

### Low-RAM and limits

- APK import limit: **512 MB** normally, **160 MB** with Low-RAM mode. Selected text/`.proto`/source/binary files: **2 MB**.
- Low-RAM analysis caps listed resources (1,500), assets (800) and class references (1,200); DEX table counts stay complete. Normal mode caps listed classes at 30,000, resources at 250,000 and assets at 5,000.
- Translation input limit: **300,000 characters** and **400 functions**.
- Translation runs on a background dispatcher; analysis runs in a `CoroutineWorker` with `setProgressAsync`, cooperative cancellation, OOM handling (marks the project failed and suggests Low-RAM mode) and `NonCancellable` status updates.

---

## 5. Security and privacy review

- **No `INTERNET` permission** in the app manifest. There is no upload path, analytics, ads or network client code. The merged release manifest carries only the permissions declared by WorkManager (`WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`) and AndroidX's `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; none of these grants network access. Verify with `aapt2 dump badging dist/recodex-1.0.0-release.apk`.
- **File validation on import:** `.apk` extension check, size limit, then ZIP structure check for `AndroidManifest.xml` in the repository, and again in the analyzer; `.proto` files are parsed before being saved as projects; source imports accept only listed extensions; binary decode imports are capped at 2 MB.
- **Sanitized names:** every file and directory name goes through `SafeNames` (path separators stripped, unsafe characters replaced, leading dots removed, length capped, fallback names). Generated files are written only when the resolved path stays under the project's generated directory.
- **Originals untouched:** imports are copied into app-private storage; deletion removes only the app-private copy, generated files and report. The user's original document is never modified.
- **No code execution:** APKs are parsed as data; JADX analyzes bytecode without running it; translated code is never compiled or executed.
- **Clear labels:** "Reconstructed Java · not original source", "Smali disassembly", "UNVERIFIED OUTPUT", "DTO scaffold", "not official protoc". Editor documents carry `isOriginal` and `origin` flags and read-only original documents cannot be edited in place.
- **Export via SAF:** the user chooses the destination in the system file picker; existing files are overwritten only by that explicit choice.
- **Backups disabled:** `allowBackup="false"`, `fullBackupContent="false"`, custom data extraction rules.
- **Silent updates do not exist.** The Planned updater row in Settings states that a future updater must ask before downloading and verify the APK signature.

---

## 6. Architecture overview

```
UI (Compose, Material 3)
   │  collectAsStateWithLifecycle / coroutines
   ▼
WorkspaceViewModel ── SAF launchers / clipboard / snackbars
   │
   ▼
RecodexRepository ──────────────► Room (projects, analyses, translations, code_files)
   │                                     ▲
   ├─ files/imports, generated, reports  │ status/progress updates
   ├─ validate + copy + sanitize         │
   ├─ enqueue WorkManager job ──► ApkAnalysisWorker ──► ApkAnalyzer
   │                                                     ├─ ResourceTableParser
   │                                                     ├─ BinaryXmlParser + ManifestAnalyzer
   │                                                     ├─ SignatureInspector
   │                                                     └─ DexParser (+ class index)
   │
   └─ report JSON (kotlinx.serialization)

core/decompile/ApkSourceService ──► DexParser + SmaliDisassembler   (Smali)
                                 └─► JADX 1.4.7                    (reconstructed Java)

core/proto  ProtoParser → ProtoSchema → ProtoDescriptors → DynamicMessage decode
                                      └► ProtoCodeGen → 8 target scaffolds

core/translate  Source → tokenizer → parser (brace / Python) → shared IR
                        → CodeRenderer (Kotlin/Java/C++/Python/JavaScript)
                        → Diagnostics (notes + unsupported features)
```

Design choices:

- **Single `:app` module** keeps the first release simple; core engines are pure Kotlin packages with no Android UI dependencies and are covered by JVM unit tests.
- **Own parsers instead of Apktool/tree-sitter on device.** `resources.arsc`, binary XML, DEX and `.proto` are parsed by RECODEX code. This keeps the APK smaller and avoids external binaries. Apktool decoding, official protoc code generation and tree-sitter remain Planned (custom replacements ship for resource decoding and proto generation) and are marked so in the app.
- **JADX on device.** `jadx-core` + `jadx-dex-input` 1.4.7 are used with `DecompilationMode.AUTO`; results are cached per class (LRU of 24).
- **Proto code generation** is a custom DTO generator, not the official `protoc` compiler: it emits plain data classes, enums, service interfaces and serialization stubs for 8 languages and labels every file as a model/DTO scaffold. Official protoc code generation is Planned. It does not bundle protobuf wire runtimes for each target. Binary decoding uses the official `protobuf-java` 3.21.12 runtime with a real `FileDescriptor` built from the parsed schema.
- **Translator** parses a shared subset into an IR. Anything outside the subset (classes, lambdas, exceptions, imports, pointers, templates, method calls, dicts, comprehensions, template literals, etc.) is skipped and listed under "Unsupported features (not translated)". Dynamic types from Python/JavaScript become `Any`/`Object`/`auto` with a note. It never compiles or runs output.

---

## 7. Automated tests

`./gradlew testDebugUnitTest` — **50 tests, all passing** in this workspace.

| Test class | Tests | Coverage |
|---|---|---|
| `ApkAnalyzerTest` | 8 | Manifest, permissions, resources, components, signatures (v1/v2/v3 + cert SHA-256), assets/DEX lists, low-RAM caps, cancellation, missing manifest, binary XML parsing |
| `DexSourceTest` | 4 | DEX structures, Smali disassembly with real opcodes, JADX Java reconstruction, source service views |
| `ProtoEngineTest` | 9 | Parser (proto2/proto3, nested types, maps, enums, services/streaming, options), validation, code generation for 8 languages, descriptor building, `DynamicMessage` decoding, hex input validation |
| `TranslationEngineTest` | 15 | Language detection, Kotlin/Java/C++/Python/JavaScript translation cases, loops, prints, lists, `len`/size/length, for-each, dynamic variables, unsupported-feature reporting, limits and invalid requests |
| `RobustnessTest` | 10 | JSON report export + round trip from disk, filename sanitizer traversal/unsafe names, oversized APK rejection, truncated APK and DEX recovery, non-ZIP `.apk` rejection, malformed proto location error, 120-message schema parse + codegen, 100-function translation, invalid language combination handling |
| `SafeNamesTest` | 4 | Filename/dir sanitizers, extension handling, human-readable byte formatting |

Fixtures are real files: `sample-signed.apk` (package `com.example.sample`, signed with v1+v2+v3 using a test key, contains `classes.dex` with `MainActivity.add/fib/greet` and `SyncService.square`, assets, `resources.arsc`), `sample-unsigned.apk`, and `addressbook.proto`.

**Not covered by automated tests in this environment:** Compose UI instrumentation tests, end-to-end SAF picker flows, WorkManager worker execution on a device/emulator, and runtime execution of generated/translated code. The UI compiles and builds into debug and release APKs, but this workspace had no emulator or device, so the Android screens were not visually exercised here. Verify on a device with `adb install`. For the Linux desktop app, the packaged JVM engine and UI state flow (analyze → select class → Java/Smali/Signatures) were exercised against a real APK in this workspace, but the container has no display server or OpenGL libraries, so the desktop window was not opened here; run `./run.sh` on a Linux desktop to view it.

---

## 8. Limitations and planned features

### Translator subset limits

Supported: functions, variables/assignments, arithmetic/comparison/logical operators, `if`/`else`, `while`, C-style/range/for-each loops, `return`/`break`/`continue`, print forms, string/number/boolean literals, simple list/array/vector literals, `len`/`length`/`size`.

Reported as unsupported (not guessed): classes/interfaces/structs/objects (methods inside classes are extracted as plain functions), imports/packages/namespaces/preprocessor directives, lambdas, method/member calls other than length, exceptions, generics, pointers, reflection, Python dicts/tuples/slices/comprehensions/decorators/async, JavaScript objects/promises/template literals/modules, conditional operator, increment in expressions, bitwise semantics (note only).

Review notes flag: dynamic types mapped to `Any`/`Object`/`auto`/deduced returns, integer division and `**`, character literals as strings, `!` → Python `not` precedence, `//=` and rounding, uninitialized variables initialized to `None`, Python functions emitted before top-level statements, Python `range` boundary adjustments. Translated output is never compiled or executed by RECODEX.

### Proto generator limits

The built-in generator is a protoc-style DTO scaffold, not official `protoc`. It does not generate wire-format encode/decode implementations for every language; add the matching protobuf runtime for production use. Binary decoding uses `protobuf-java` on device and renders unknown fields by number; map/oneof/enum display comes from the descriptor built from the schema.

### APK analysis limits

- JADX reconstruction is best-effort; obfuscated or inconsistent classes may be partially reconstructed, and warnings are shown.
- The resource parser handles standard `resources.arsc`; compact or protected resource tables may yield partial results with warnings.
- Large APKs may hit low-RAM caps; counts versus listed classes are explained in the UI/warnings.
- Signature verification checks local structures and certificates; it does not assess whether an app is safe or malicious.

### Planned (not built, marked "Planned" in the app)

- Apktool resource decoding (custom `resources.arsc` parser ships instead)
- Official protoc code generation (custom DTO scaffold generator ships instead)
- Tree-sitter source parsing (built-in subset parsers ship instead)
- Desktop UI for Windows (the Linux desktop app ships in `:desktop`)
- Automatic update checks (must ask before downloading and verify the APK signature; never silent)
- Optional AI assistance (would require explicit consent before any data leaves the device)

---

## 9. Ethical use

Use RECODEX only with APKs and code that you own or have explicit permission to inspect. RECODEX does not bypass licensing, security or authentication, does not steal credentials or private data, does not modify APKs, and does not run imported apps.

## 10. Dependencies

Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, Compose BOM 2024.10.01 (Material 3, material-icons-extended), Compose Desktop 1.7.3 (`:desktop`), Navigation Compose 2.8.4, Room 2.6.1 (KSP), WorkManager 2.10.0, kotlinx-coroutines 1.9.0, kotlinx-serialization-json 1.7.3, JADX core + dex-input 1.4.7 (Guava 33.3.1-android on Android, 33.3.1-jre on desktop), protobuf-java 3.21.12, slf4j-nop 2.0.6, desugaring 2.1.3, JUnit 4.13.2 for unit tests. JetBrains Mono is bundled in `res/font`.
