# Kaporvia

**Digital Wardrobe & Outfit Planner**

![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Native-7F52FF?logo=kotlin&logoColor=white)
![Supabase](https://img.shields.io/badge/Supabase-PostgreSQL-3FCF8E?logo=supabase&logoColor=white)
![Room](https://img.shields.io/badge/Room-Schema%20v6-526D82)
![Tests](https://img.shields.io/badge/Automated%20tests-111%2F111%20passed-238636)

Kaporvia is a native Android application that helps users organize their clothing, build outfits, discover suitable combinations, plan what to wear and prepare travel packing lists. An offline-first architecture combines local persistence with authenticated cloud synchronization, so users can work with their wardrobe even when connectivity is limited.

Developed as the final project for **CSE489 — Department of Computer Science and Engineering, BRAC University (Fall 2026)**.

[Project features](#features) · [Architecture](#architecture) · [Getting started](#getting-started) · [Testing](#testing) · [Project documentation](#project-documentation)

## Features

| No. | Feature | Description |
| --- | --- | --- |
| F01 | Clothing Management | Add, view, edit and delete clothing items in a personal digital wardrobe. |
| F02 | Clothing Photo Attachment | Attach, replace or remove clothing photographs using the camera or gallery. |
| F03 | Categories & Search | Manage clothing categories and find garments using search, filters and sorting. |
| F04 | Seasonal Collections | Organize existing garments into seasonal or personalized collections without duplicating clothing records. |
| F05 | Manual Outfit Builder | Compose outfits on an interactive canvas with dragging, scaling, rotation and layer controls. |
| F06 | Basic Outfit Suggestions | Generate rule-based combinations of tops, bottoms and footwear using color compatibility, occasion and collection filters. |
| F07 | Saved Outfit Management | View visual previews, search, sort, edit, duplicate and delete saved outfits. |
| F08 | Outfit Ratings & Notes | Record and update five-star ratings and personal styling notes for outfits. |
| F09 | Outfit Calendar Planner | Schedule saved outfits for specific dates, update plans and configure reminder notifications. |
| F10 | Travel Packing Lists | Create trips, select wardrobe items, track packed/unpacked status and calculate packing progress. |

Additional functionality includes email/password registration, sign-in, account-specific data, profile management, light/dark/system appearance settings and background synchronization.

Outfit recommendations are calculated locally using deterministic rules. Kaporvia does not use a generative AI service at runtime.

## Application navigation

| Wardrobe | Studio | Add (+) | Planner | Profile |
| --- | --- | --- | --- | --- |
| All clothing and collections | Outfit canvas, recommendations and saved outfits | Create new records | Outfit calendar and packing lists | Account, appearance and synchronization |

A typical workflow is to register, create clothing categories, add garments with photos, organize a collection, build or generate an outfit, save it, plan an upcoming date and prepare a packing checklist.

## Technology stack

| Layer | Technology |
| --- | --- |
| Android application | Kotlin, XML layouts, Android Views, Material Components |
| Architecture | ViewModels, repositories, reactive Room queries, Kotlin coroutines |
| Local persistence | Room / SQLite, schema version 6, KSP |
| Cloud backend | Supabase PostgreSQL, Auth, PostgREST and Storage |
| Networking | OkHttp, authenticated HTTPS REST requests |
| Background work | WorkManager for synchronization and reminder scheduling |
| Testing | JUnit, AndroidX Test and Espresso dependencies |
| Build | Gradle Kotlin DSL, Gradle Wrapper and Android Studio |
| Version control | Git and GitHub |

## Architecture

```mermaid
flowchart TD
    UI[Android UI · Kotlin and XML] --> VM[ViewModels and controllers]
    VM --> REPO[Repositories and validation rules]
    REPO --> ROOM[(Room SQLite v6)]
    ROOM --- OUTBOX[Durable synchronization outbox]
    OUTBOX <--> SYNC[WorkManager and REST synchronization]
    SYNC <--> DB[(Supabase PostgreSQL)]
    SYNC <--> STORAGE[Private photo storage]
    REPO <--> AUTH[Supabase Auth and session management]
    ROOM --> REMINDER[WorkManager reminder jobs]
    REMINDER --> NOTIFY[Android notifications]
```

Local wardrobe changes are written transactionally to Room together with their pending synchronization markers. When connectivity is available, background work pushes pending changes and pulls remote updates. Revision checks detect conflicting changes, while soft-deletion timestamps allow deletions to be reconciled across devices. The local database remains the source for the wardrobe UI.

### Database design

The cloud database has **10 application tables**, with authentication managed separately by Supabase:

- Account: `profiles`
- Wardrobe: `clothing_categories`, `clothing_items`
- Collections: `seasonal_collections`, `collection_items`
- Outfits and feedback: `outfits`, `outfit_items`
- Calendar: `calendar_plans`
- Packing: `packing_lists`, `packing_items`

Room v6 mirrors the nine wardrobe-domain tables and adds `wardrobe_outbox` for durable pending changes. Ratings and notes are fields on `outfits`; recommendations and packing progress are computed rather than stored in separate result tables. Photographs are stored in the private `wardrobe-photos` bucket and linked through clothing records.

See the [database ERD](Schema%20DB/kaporvia%20DB%20schema.pdf), [schema image](Schema%20DB/Kaporvia%20DB%20schema.png), [PostgreSQL migration](supabase/migrations/20261205213050_initial_kaporvia_schema.sql) and [Room v6 schema](app/schemas/com.kaporvia.android.data.local.WardrobeDatabase/6.json).

### Security and data integrity

- Supabase Auth identifies users; PostgreSQL row-level security restricts access to owner-scoped records.
- Composite foreign keys enforce same-owner references between related records.
- Session credentials are stored using Android Keystore-backed encryption; passwords are not persisted by the app.
- The local database and photo files are app-private but are not independently encrypted vaults.
- Privileged backend keys must never be embedded in the app. Local client configuration is excluded from version control.
- Offline access is limited by the cached session/profile policy; new registration and sign-in require connectivity.

## Getting started

### Prerequisites

- Android Studio with support for the project's pinned Android Gradle Plugin and Gradle Wrapper.
- Android SDK 37 for compilation; an emulator or Android device running API 26 or later.
- A compatible Gradle runtime JDK (use Android Studio's configured Gradle JDK).
- Git and internet access for dependency downloads and backend authentication.
- A hosted Supabase project configured with the application schema and email/password authentication.

The project currently declares `minSdk = 26`, `targetSdk = 37` and `compileSdk = 37`. The recorded instrumentation environment is Android 15 (API 35), x86_64 with 4 KB memory pages. The pinned versions are defined in [libs.versions.toml](gradle/libs.versions.toml) and [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties).

### 1. Clone the repository

```bash
git clone --branch feature/wardrobe-foundation https://github.com/taysirchowdhury/kaporvia-android.git
cd kaporvia-android
```

### 2. Configure Supabase

For an existing Kaporvia backend, use its authorized project URL and client publishable key. For a new, empty hosted Supabase project, apply the [initial SQL migration](supabase/migrations/20261205213050_initial_kaporvia_schema.sql) once through the Supabase SQL Editor or configured CLI migration workflow. It creates the application tables, ownership constraints, access policies, profile trigger and private storage bucket. Do **not** rerun it against an already provisioned database.

Configure email/password authentication and follow any email-confirmation requirements in your Supabase project before signing in.

On Windows, run the existing setup helper from the repository root:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\Configure-Backend.ps1
```

Alternatively, create `secrets.properties` in the repository root with your actual **client-safe** configuration (the values below are placeholders):

```properties
SUPABASE_URL=https://yourprojectref.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_your_project_key
```

The app expects a hosted Supabase URL and an `sb_publishable_` key. Never use a `service_role` key, database password or other privileged credential. `secrets.properties` is gitignored. A build can succeed without backend configuration, but authentication will not work until the correct settings are provided.

### 3. Build and run

1. Open the cloned repository in Android Studio and allow Gradle synchronization to finish.
2. Install the required SDK components if prompted.
3. Start an emulator or connect an Android device and select the `app` run configuration.
4. Click **Run**, register or sign in, create categories and add clothing.

For a command-line debug build on Windows:

```powershell
.\gradlew.bat assembleDebug --console=plain
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

On macOS/Linux, use `./gradlew` instead of `.\gradlew.bat`.

## Testing

The final feature implementation checkpoint (`fbbd6b2`) passed the recorded clean build, lint and automated regression suites on December 8, 2026.

| Verification | Recorded result |
| --- | --- |
| Unit tests | 62/62 passed |
| Instrumentation tests | 49/49 passed |
| Total | **111/111 passed** |
| Failed, skipped or duplicate tests | 0 |
| Debug APK and lint tasks | Passed |
| Room migration 5 → 6 | Automated migration test passed |

With a dedicated test emulator running, execute from the repository root:

```powershell
.\gradlew.bat clean assembleDebug testDebugUnitTest lintDebug connectedDebugAndroidTest --console=plain
```

The suites exercise validation, ownership, migrations, repository behavior, photo handling, canvas operations, recommendation rules, reminders, packing and synchronization logic. Simulated network tests do not certify the live Supabase deployment. Manual UI acceptance, real notification delivery, live multi-device synchronization and 16 KB runtime compatibility are separate checks; comprehensive completion of these checks has not been established by the recorded automated results.

Feature-specific acceptance plans and development notes are available in [`docs/`](docs/).

## Repository structure

```text
kaporvia-android/
├── app/
│   ├── src/main/java/com/kaporvia/android/
│   │   ├── auth/              # Authentication and session handling
│   │   ├── data/              # Rules, repositories, Room, photos and sync
│   │   ├── wardrobe/          # Wardrobe and outfit studio
│   │   └── planner/           # Calendar, reminders and packing lists
│   ├── src/main/res/          # XML layouts, strings, themes and assets
│   ├── src/test/              # Unit tests
│   ├── src/androidTest/       # Instrumentation tests
│   └── schemas/               # Exported Room schemas v1–v6
├── docs/                      # Project report, AI declaration and acceptance plans
├── Schema DB/                 # Database ERD (PDF and PNG)
├── Wireframe diagram/         # Final wireframe PDF
├── supabase/migrations/        # PostgreSQL schema and security policies
├── tools/                     # Local backend configuration helper
├── gradle/                    # Gradle wrapper and version catalog
└── README.md
```

## Project documentation

| Deliverable | File |
| --- | --- |
| Final project report | [Project report (PDF)](docs/CSE489_23101089_Mohammad_Taysir_Chowdhury_Kaporvia.pdf) |
| AI usage declaration | [Declaration and selected prompts (PDF)](docs/AI%20declaration.pdf) |
| Database schema | [ERD (PDF)](Schema%20DB/kaporvia%20DB%20schema.pdf) · [ERD (PNG)](Schema%20DB/Kaporvia%20DB%20schema.png) |
| Final wireframe | [Wireframe diagram (PDF)](Wireframe%20diagram/Kaporvia-Final-Wireframe-Diagram.pdf) |
| Database source | [SQL migration](supabase/migrations/20261205213050_initial_kaporvia_schema.sql) · [Room schema v6](app/schemas/com.kaporvia.android.data.local.WardrobeDatabase/6.json) |
| Development and testing | [Technical documentation](docs/) · [F10 acceptance plan](docs/F10_TRAVEL_PACKING_ACCEPTANCE.md) |

## Current limitations and future enhancements

- Recommendations use bounded color/occasion rules rather than weather, fit prediction or machine learning.
- Reminder delivery depends on Android permissions and background scheduling; it is not an exact alarm.
- Synchronization conflicts retain pending changes and may require user intervention.
- Potential enhancements include automatic clothing recognition and background removal, weather-aware recommendations, wardrobe usage insights and improved multi-device conflict resolution.

## Author

**Mohammad Taysir Chowdhury**  
Computer Science and Engineering, BRAC University  
CSE489 — Final Project, Fall 2026

GitHub: [@taysirchowdhury](https://github.com/taysirchowdhury)

## References and AI disclosure

- [Android Developers](https://developer.android.com/)
- [Supabase documentation](https://supabase.com/docs)
- [DBML documentation](https://dbml.dbdiagram.io/docs/)

ChatGPT was used extensively as an AI-assisted development and learning tool, including implementation, debugging, testing and documentation. See the [AI usage declaration](docs/AI%20declaration.pdf) for the disclosure and selected original prompts.

This repository is an academic project. No open-source license is asserted by this README.
