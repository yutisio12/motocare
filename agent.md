# MotoCare — Agent Guide

> **Read order:** `agent.md` → `context.md` → `plan.md` → the relevant files in `references/` before touching code.
>
> - `references/` + `context.md` define **what** MotoCare is.
> - `plan.md` defines **in what order** it gets built and what "done" means.
> - This file defines **how** to work in this repository.

Last updated: 2026-12-21

---

## 1. Mission

Build **MotoCare**, a Kotlin Multiplatform (Android + iOS) motorcycle companion app with:

1. Motorcycle and odometer management.
2. Dual-trigger maintenance reminders (distance and time).
3. A background-capable, Strava-style GPS trip tracker.
4. A service logbook with itemized costs and receipt photos.
5. Supabase cloud sync plus XML and Google Drive backup/restore.

The app is **offline-first**, uses **shared Compose Multiplatform UI**, and follows **Clean Architecture + MVI/MVVM with `StateFlow`**.

## 2. Current State

- The repository contains `references/`, `.gitignore`, and these planning documents.
- **No Gradle project or application source exists yet.**
- Step 1 (foundation) has been designed but **not implemented**. Do not treat the proposed files in `context.md` as approved until the user confirms Step 1.
- Always update `plan.md` when a step starts or finishes.

## 3. Non-Negotiable Rules

### 3.1 UI conversion

- Rebuild every screen from `references/` with **native Compose Multiplatform** in `commonMain`.
- **Never** use `WebView`, raw HTML/CSS, or embedded web pages.
- Follow the visual hierarchy, spacing, radii, typography, color tokens, gradients, and component states in `references/motocare_design_system.md` and the six reference screens.
- Use `MotoCareTheme` tokens and shared components from `core/designsystem`. Do not scatter raw hex colors, arbitrary radii, or ad-hoc text styles through screens.
- The app is **dark-mode only**. Do not add a light theme.
- Preserve the copy style: English UI labels, Indonesian component names (`Oli Mesin`, `Oli Matic`, etc.), `km`, `km/h`, `HH:MM:SS` duration, and `Rp` currency with Indonesian-style thousands separators (`Rp 185,000`).
- All odometer, distance, speed, duration, and currency figures must use tabular numerals.
- Every interactive element in a reference must be wired to a ViewModel intent/state. No dead buttons.
- Reference screens are not exhaustive. Onboarding, auth, pickers, empty/loading/error states, and confirmations must be added using the same design language.

### 3.2 Architecture

- Shared UI and presentation live in `composeApp/src/commonMain`.
- Platform code lives behind `expect`/`actual` and is limited to things that genuinely need a platform API (location, foreground service, CoreLocation, camera/gallery pickers, image compression, file import/export, secure storage, Google Sign-In integration).
- **Dependency rule:** features/presentation → domain ← data/platform. Domain must not import Compose, Android, UIKit, Ktor, Supabase, SQLDelight, or DataStore.
- UI reads state from ViewModels. Screens must not call repositories, SQLDelight, Supabase, or Ktor directly.
- Use **MVI**:
  - `XxxUiState` — immutable data class.
  - `XxxUiIntent` — sealed interface of user actions.
  - `XxxUiEffect` — sealed interface for one-off events (navigation, snackbars).
  - `XxxViewModel` — extends the shared `MviViewModel`, exposes `StateFlow<XxxUiState>`.
- Inject dependencies with **Koin**. Register ViewModels with Koin; screens obtain them with `koinViewModel()`.
- Keep business rules in pure domain use cases/calculators. The reminder engine and Haversine/filter logic must be unit-testable without a device.
- Inject time (`Clock`/`TodayProvider`) and dispatchers. Do not call `systemNow()` or hard-code `Dispatchers.IO` in domain code.

### 3.3 Offline-first and data integrity

- The local SQLDelight database is the **source of truth for the UI**.
- A local user action writes to the local database first, in a transaction, and observations update the UI automatically.
- Remote work (Supabase upload, sync, Drive backup) never blocks local saving.
- Multi-row invariants must be atomic:
  - **Save trip:** insert trip + add exact `distance_m` to `motorcycles.current_odometer_m` in one transaction.
  - **Save service record:** insert/update header + items + update linked maintenance baselines in one transaction.
- Canonical units:
  - Odometer, trip distance, and service odometer are stored as integer **meters**.
  - Service limits are stored in **km** and **months**.
  - Money is `Long` **integer IDR**; never use `Double` for money.
- PostgreSQL generated columns are **read-only**. Never send them in Supabase insert/upsert DTOs.
- Soft deletes use `deleted_at`; do not hard-delete synced rows unless the sync design explicitly says so.
- Receipts are stored in the private bucket `receipts` under `{user_id}/{record_id}.jpg`; the database stores the object key `receipts/{user_id}/{record_id}.jpg`, never a signed URL or public URL.
- Local file paths and signed URLs are never persisted in synced fields.

### 3.4 Domain rules that must not drift

- Six master components per motorcycle, with stable keys:
  `engine_oil`, `cvt_oil`, `throttle_body`, `radiator_coolant`, `v_belt`, `tires`.
- Reminder calculation:
  - `remainingKm = (lastServiceKm + limitKm) - currentOdometerKm`
  - `remainingDays = daysBetween(today, lastServiceDate + limitMonths)`
  - `OVERDUE` if `remainingKm <= 0` OR `remainingDays <= 0`
  - `WARNING` if `remainingKm <= 10% of limitKm` OR `remainingDays <= 7`
  - `SAFE` otherwise
  - Worst status wins.
- GPS filter:
  - Discard fixes with accuracy **worse than 20 m** (`accuracy > 20 m`).
  - Discard fixes whose displacement from the last accepted fix is **less than 5 m**.
  - Accumulate distance with the **Haversine formula** over accepted points only.
- Receipt image compression: max width **1080 px**, JPEG quality **~75%**.
- Saving a service must update the linked maintenance items' `last_service_date` and `last_service_km`; editing/deleting records must not leave reminders stale.
- These thresholds need boundary unit tests (0, exactly 10%, exactly 7 days, accuracy 20 m, displacement 5 m).

### 3.5 Security and secrets

- Only the Supabase **anon/publishable key** may ever be shipped in the app. Never embed or commit the `service_role` key.
- RLS is the server-side security boundary; the client must still scope queries by the signed-in user.
- Do not log tokens, receipt URLs, email contents, or precise location data in production logs.
- Put secrets and local configuration in untracked files (`local.properties`, environment variables, or platform config not committed). Ensure `.gitignore` covers them before adding configuration.

## 4. Target Project Structure

```text
androidApp/                  # Thin Android application host
composeApp/
  src/commonMain/
    composeResources/        # Fonts, strings, images
    sqldelight/              # Local DB schema and queries
    kotlin/com/motocare/app/
      core/designsystem/     # MotoCareTheme + shared components
      core/mvi/              # Shared MVI base classes
      core/common/           # Formatters, clock, Haversine, Result helpers
      domain/                # Pure models, repository interfaces, use cases
      data/                  # SQLDelight, Supabase, Drive, backup, repositories
      platform/              # expect declarations
      feature/               # dashboard, tracker, servicelog, reminders, syncbackup, motorcycles
      navigation/            # AppNavHost, bottom bar, routes
      di/                    # Koin modules
  src/androidMain/           # actual implementations, Android manifest
  src/iosMain/               # actual implementations, iOS entry point
  src/commonTest/            # Pure domain tests
  src/androidHostTest/       # JVM/DB tests
iosApp/                      # Xcode host project
supabase/migrations/         # PostgreSQL schema, RLS, storage policies
references/                  # Read-only design source of truth
```

Keep this structure unless a real need forces a change; record the reason in `context.md` and `plan.md`.

## 5. Coding Conventions

- Package root: `com.motocare.app` (Android application ID `com.motocare.app`, Android host namespace `com.motocare.app.android`).
- Kotlin official style, 4-space indentation, trailing commas where the codebase uses them.
- Names:
  - `XxxScreen`, `XxxViewModel`, `XxxUiState`, `XxxUiIntent`, `XxxUiEffect`.
  - `XxxRepository` (domain interface), `XxxRepositoryImpl` (data).
  - `SaveXxxUseCase`, `ObserveXxxUseCase`, `RecordTripUseCase`, etc.
  - SQL tables/columns in `snake_case`; PostgreSQL tables plural.
- State and domain models should be immutable (`val`, `data class`, `@Immutable` for UI state where useful).
- No `GlobalScope`. Use `viewModelScope` or injected application/service scopes appropriately.
- Handle errors explicitly. Do not use empty `catch` blocks; map failures into UI state or a typed `Result`.
- User-facing strings belong in Compose resources where practical. Keep the exact copy from the references unless the design changes.
- Use `kotlinx-datetime` in common code for dates/timestamps. Never use `java.time` in `commonMain`.
- Store timestamps in UTC; store calendar dates as `YYYY-MM-DD`.
- Do not use floating-point equality for money. Compare integer IDR values.

## 6. Verification

Run checks before claiming a step is complete. The Gradle project does not exist yet; once Step 1 is implemented:

```powershell
# Windows
.\gradlew.bat :androidApp:assembleDebug
.\gradlew.bat :composeApp:tasks --all    # discover exact KMP test/lint task names
```

```bash
# macOS/Linux
./gradlew :androidApp:assembleDebug
./gradlew :composeApp:tasks --all
```

- Run the relevant shared/host unit tests for every change. At minimum, domain logic changes require tests.
- iOS compilation and simulator/device checks require macOS with Xcode; they cannot be verified from the Windows workspace. State this honestly in status updates.
- Apply the Supabase migration to a disposable project/database before marking Step 1 done. Do not run destructive SQL against a user's real project.
- Do not report a build, test, or migration as passing unless you actually ran it and saw it pass.

### Definition of Done for a step

- [ ] All items in the step's scope in `plan.md` are implemented (no placeholder features).
- [ ] Reference UI is matched with native Compose in `commonMain`; interactive states are wired.
- [ ] Domain tests and transaction tests relevant to the step pass on available targets.
- [ ] Platform behaviour is tested on a device/emulator where possible, or explicitly listed as unverified.
- [ ] No secrets, generated files, or build output are staged.
- [ ] `plan.md` status and `context.md` decisions are updated.

## 7. Workflow

1. Read `agent.md`, `context.md`, `plan.md`, and the relevant reference files.
2. Check `git status` and existing files before editing; never overwrite unrelated user work.
3. Work on one step at a time. The original working agreement is to **wait for user confirmation after Step 1** before implementing Step 2, and continue incrementally after that.
4. When a requirement is ambiguous, choose the option most consistent with the references, record it in `context.md`, and ask only if it materially changes product behaviour.
5. Do not edit `references/` to make code generation easier.
6. At the end of each work session, update the progress log in `plan.md` and any changed decisions.

## 8. Known Traps

- **AGP 9 module setup:** use `com.android.kotlin.multiplatform.library` in `composeApp`; never apply `org.jetbrains.kotlin.android` or `com.android.application` together with the Kotlin Multiplatform plugin. The Android application lives in `androidApp`.
- **SDK levels:** Compose Multiplatform 1.13.0 requires `compileSdk 37.1` and `minSdk 24`.
- **Material icons:** Compose Multiplatform does not publish `material-icons-extended` at the Compose version; it is pinned separately (1.7.3). Do not change it without verifying resolution.
- **SQLite vs PostgreSQL:** do not rely on generated columns in SQLDelight/Android's platform SQLite. Recompute derived values in Kotlin/local queries; use PostgreSQL generated columns only server-side.
- **Migrations:** SQLDelight migrations must be added incrementally as later steps introduce tables. Never edit an already-shipped schema without a migration.
- **Android GPS:** foreground service needs the correct foreground-service type and permissions (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS` on API 33+). Handle permission denial gracefully.
- **iOS GPS:** background tracking needs `UIBackgroundModes` = `location` and the appropriate `NSLocation...` usage strings in `Info.plist`, plus `allowsBackgroundLocationUpdates` and `showsBackgroundLocationIndicator`.
- **Receipt path:** Supabase Storage API takes the object key `{user_id}/{record_id}.jpg` for bucket `receipts`; the database value is `receipts/{user_id}/{record_id}.jpg`.
- **Generated columns:** `subtotal`, `grand_total`, `total_parts_cost` (trigger-owned), `next_service_*`, `distance_km`, and `*_km` odometer fields are server-managed. Exclude them from write DTOs.
- **Soft-deleted records:** every sync read and analytics query must filter `deleted_at IS NULL` unless explicitly inspecting tombstones.
- **Formatting:** use centralized formatters; do not scatter `String.format` calls across screens.
