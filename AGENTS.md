# Project Context & AI Guidelines

## 1. Tech Stack & Architecture
- **Language:** Java 17 (`sourceCompatibility` / `targetCompatibility` = `JavaVersion.VERSION_17`). Projekt nie używa Kotlina ani Jetpack Compose.
- **Min / Target / Compile SDK:** `minSdk 33`, `targetSdk 37`, `compileSdk 37` (minor API level 1), AGP 9.x z Version Catalog (`gradle/libs.versions.toml`).
- **Package / Namespace:** `app.mtkacz.reminder`.
- **Architecture:** Warstwowa architektura **MVVM (Model–View–ViewModel)** oparta o `androidx.lifecycle.ViewModel`, `LiveData` oraz wzorzec **Repository** (bez ViewBinding — widoki wiązane przez `findViewById`), zapewniająca ścisłe oddzielenie warstwy prezentacji, logiki biznesowej i dostępu do danych:
  - `ui/` — warstwa prezentacji (`Activity`, `Fragment`, `BottomSheetDialogFragment`, dialogi, widoki niestandardowe w `ui/view/`) oraz powiązane klasy `ViewModel` zarządzające stanem ekranu (`LiveData`)
  - `adapter/` — adaptery `RecyclerView` (`TaskAdapter`, `ScheduleAdapter`)
  - `data/` — warstwa dostępu do danych: Room (`AppDatabase` v9, `Task`, `TaskDao`), serializacja (`CsvTaskSerializer`) oraz `TaskRepository`
  - `sync/` — synchronizacja i operacje chmurowe Google Drive (`SyncEngine`, `SyncScheduler`, `SyncWorker`, `DriveSyncClient`, `GoogleDriveApi`, `GoogleAuthManager`, `TaskSyncMapper`)
  - `receiver/` — odbiorniki systemowe (`NotificationReceiver`, `BootReceiver`)
  - `util/` — logika domenowa cykliczności/alarmów oraz klasy pomocnicze (`AlarmHelper`, `RecurrenceUtils`, `EdgeToEdgeHelper`, `PreferencesManager`, `LocaleHelper`, `PickerHelper`, `ColorPalette`, `DateManager`, `ThemeHelper`)
- **Backend / Services & Persistence:**
  - **Offline-first:** Lokalna baza Room (`reminder_database`) + `SharedPreferences` (`PreferencesManager`).
  - **Cloud Sync (opcjonalny tryb Google Drive):** Google Drive REST API v3 (`appDataFolder`) przez Retrofit + OkHttp + Gson; logowanie i autoryzacja przez AndroidX Credential Manager (`androidx.credentials`, `googleid`) + Google Identity `AuthorizationClient`; synchronizacja w tle przez `WorkManager`.
  - **Alarmy i powiadomienia:** `AlarmManager` (exact alarms) + `NotificationReceiver` + przywracanie po restarcie w `BootReceiver`.
- **UI:** XML Views + Material 3 (`Theme.Material3.DayNight.NoActionBar`), obsługa Dynamic Colors (`ReminderApplication`) oraz Edge-to-Edge (`EdgeToEdgeHelper`).

## 2. Coding Standards & Rules
- **Zasada przyrostowa (bez przebudowy całości):** Nowoczesne wzorce (`java.time`, `ListAdapter`/`DiffUtil`, role kolorów i typografia Material 3) stosuj w nowo tworzonym kodzie oraz przy okazji modyfikacji konkretnego fragmentu/klasy. Nie refaktoruj niepowiązanych plików ani całych warstw bez wyraźnej prośby.
- Nie używaj przestarzałych API (`@Deprecated`). Jeśli metoda jest oznaczona jako deprecated, zastosuj lub zaproponuj aktualny zamiennik z AndroidX / Material 3 / SDK 33–37 (np. `ActivityResultLauncher`, `CredentialManager`, `AppCompatDelegate.setApplicationLocales`, `OnBackPressedCallback`, `FragmentResultListener`).
- **Daty i czas (`java.time`):** W nowym i modyfikowanym kodzie preferuj natywne API `java.time` (`Instant`, `LocalDate`, `LocalDateTime`, `ZonedDateTime`, `DateTimeFormatter`) zamiast `java.util.Calendar` i `SimpleDateFormat` (`minSdk 33` wspiera je bez desugaringu).
- **Null-safety i styl Java 17:** Konsekwentnie stosuj `@NonNull` / `@Nullable` (`androidx.annotation`), oznaczaj niemutowalne pola jako `final`, preferuj niemutowalne kolekcje (`List.of`, `Set.of`, `Map.of`, `Collections.unmodifiableList`) oraz nowoczesne konstrukcje Java 17 (`record`, wyrażenia `switch`, pattern matching dla `instanceof`, text blocks) w nowym i modyfikowanym kodzie.
- **Architektura MVVM i separacja warstw (Presentation / Business Logic / Data Access):**
  - **Warstwa prezentacji (`Activity`, `Fragment`, dialogi, adaptery):** Odpowiada wyłącznie za bindowanie i aktualizację widoków (`findViewById`), obsługę zdarzeń UI, nawigację, wyświetlanie dialogów/pickerów/`Snackbar`ów, żądania uprawnień runtime oraz obserwację `LiveData` z `ViewModel`. Nie umieszczaj w `Activity` ani `Fragment` logiki biznesowej, walidacji domenowej, operacji I/O (CSV, sieć, Google Drive API) ani bezpośrednich wywołań `AppDatabase.databaseExecutor`, `TaskRepository`, `TaskDao` czy `DriveSyncClient`.
  - **Warstwa `ViewModel` (`androidx.lifecycle.ViewModel`):** Przechowuje stan ekranu (jako niemutowalne obiekty stanu, np. `record` wystawiane przez `LiveData<UiState>`) oraz jednorazowe zdarzenia UI (`UiEvent`). Przetwarza akcje użytkownika, wykonuje walidację i transformację danych formularza oraz deleguje operacje biznesowe i dostęp do danych do warstwy `Repository` / `sync`. `ViewModel` nie może utrzymywać referencji do `View`, `Activity`, `Fragment` ani `Context` aktywności.
  - **Warstwa logiki biznesowej i dostępu do danych (`TaskRepository`, `sync/`, `RecurrenceUtils`, `AlarmHelper`, `PreferencesManager`):** Hermetyzuje operacje na bazie Room, serializację CSV, komunikację z Google Drive REST API, odświeżanie tokenów OAuth, wyliczanie cykliczności oraz planowanie alarmów i zadań `WorkManager`.
- **Wątki, cykl życia i baza danych:** Operacje na Room oraz I/O wykonuj wyłącznie poza wątkiem głównym przez `AppDatabase.databaseExecutor` (wewnątrz warstwy `Repository` / `ViewModel`, nigdy bezpośrednio w `Activity`/`Fragment`). Do przekazywania stanu do UI używaj `LiveData` obserwowanego z właściwym `LifecycleOwner` (`this` w `Activity`, `getViewLifecycleOwner()` w `Fragment`). Przy powrocie na wątek główny używaj `ContextCompat.getMainExecutor(context)` oraz pilnuj bezpieczeństwa cyklu życia (`isAdded()` w `Fragment`, `!isFinishing() && !isDestroyed()` w `Activity`).
- **Spójność danych i synchronizacji:** Wszelkie mutacje zadań wykonuj przez `TaskRepository` (nie bezpośrednio przez `TaskDao`), aby zachować poprawną obsługę `syncUuid`, `updatedAt`, flagi `isDirty`, soft-delete (`isDeleted` w trybie Google Drive), harmonogramu alarmów (`AlarmHelper`) i auto-sync (`SyncScheduler`).
- **Migracje Room:** Każda zmiana schematu tabeli `tasks` wymaga podbicia wersji w `AppDatabase`, jawnej migracji (`Migration`) bez niszczenia danych oraz testu migracji.
- **Edge-to-Edge i Predictive Back:** Każda nowa `Activity` musi wywoływać `EdgeToEdgeHelper.enable(this)` przed `super.onCreate(...)`, prawidłowo aplikować insety systemowe (`EdgeToEdgeHelper`) oraz obsługiwać cofanie przez `OnBackPressedCallback`.
- **Testy jednostkowe (obowiązkowe — wyłącznie JUnit 6 w `app/src/test/`):**
  - W lokalnych testach jednostkowych (`app/src/test/`) używaj **wyłącznie JUnit 6 (JUnit Jupiter 6.x, `useJUnitPlatform()`)** — nie używaj JUnit 4 (`org.junit.Test`, `org.junit.Assert`, `@RunWith`, `junit-vintage-engine`). `androidx.test.ext:junit` pozostaje wyłącznie dla testów instrumentalnych na urządzeniu w `app/src/androidTest/`.
  - Przy każdym dodaniu lub modyfikacji klasy Java zawierającej logikę biznesową, domenową, repozytoryjną, synchronizacji, cykliczności, planowania alarmów/odbiorników lub parsowania danych zawsze dopisuj nowe lub aktualizuj istniejące testy jednostkowe w `app/src/test/`.
  - Tam, gdzie weryfikowanych jest wiele wariantów danych wejściowych lub warunków brzegowych, stosuj **testy parametryzowane JUnit 6** (`@ParameterizedTest` / `@ParameterizedClass` z `@MethodSource`, `@FieldSource`, `@CsvSource`, `@ValueSource`, `@EnumSource`, `@NullAndEmptySource`), grupowanie `@Nested` oraz asercje `assertAll(...)`.
  - Projektuj klasy `ViewModel` oraz modyfikowane klasy w sposób umożliwiający czyste testowanie na JVM bez środowiska Android (np. przez konstruktory/metody `@VisibleForTesting` przyjmujące wstrzyknięte repozytoria, `PreferencesManager` oraz synchroniczny `Executor`, a także wydzielanie logiki decyzyjnej od wywołań systemowych Androida).

## 3. UI & Resources
- Żadnych zahardkodowanych tekstów w kodzie ani layoutach — wszystkie stringi dodawaj równolegle do:
  - `app/src/main/res/values/strings.xml` (EN — domyślny)
  - `app/src/main/res/values-pl/strings.xml` (PL)
- **Material 3 (Tonal Design & Dynamic Colors):**
  - Preferuj role kolorystyczne M3 (`?attr/colorSurfaceContainerLow`, `?attr/colorSurfaceContainer`, `?attr/colorSurfaceContainerHigh`, `?attr/colorPrimaryContainer`, `?attr/colorOnPrimaryContainer`, `?attr/colorOutlineVariant`, `?attr/colorOnSurface`) zamiast ręcznych cieni i stałych szarości, aby zapewnić pełną zgodność z Dark Mode i Material You.
  - Stosuj skalę typografii M3 (`?attr/textAppearanceTitleMedium`, `?attr/textAppearanceBodyMedium`, `?attr/textAppearanceLabelLarge`) zamiast ręcznych `textSize`/`textStyle`.
  - Wybieraj komponenty Material 3 (`MaterialToolbar`, `MaterialButton`, `MaterialCardView`, `MaterialSwitch`, `MaterialDivider`, `Chip`, `MaterialAlertDialogBuilder`) zamiast klasycznych kontrolek `android.widget.*`.
- **Listy, stany UI i dostępność:**
  - W nowych lub modyfikowanych adapterach używaj `ListAdapter` + `DiffUtil` zamiast `notifyDataSetChanged()`.
  - Dbaj o czytelne stany *empty / loading / error* oraz komunikaty UX (`Snackbar` z opcjonalną akcją zamiast `Toast`, tam gdzie to zasadne).
  - Zapewniaj dostępność (A11y): minimalny rozmiar celu dotykowego `48dp × 48dp`, `contentDescription` na przyciskach z ikonami (`@null` dla ikon dekoracyjnych), skalowanie tekstu (`sp`) i płaską hierarchię layoutów (`ConstraintLayout` przy bardziej złożonych widokach).
- Zachowuj spójność z istniejącymi zasobami i stylami w `colors.xml`, `picker_colors.xml`, `values-night/` oraz `themes.xml` (`Widget.Reminder.*`, `ShapeAppearance.Reminder.*`, `ThemeOverlay.Reminder.*`). Powtarzalne wymiary wydzielaj do stylów lub `dimens.xml`.

## 4. Workflow & Response Format
- Odpowiadaj zwięźle i technicznie po polsku. Komentarze w kodzie, nazwy klas, metod, zmiennych oraz komunikaty logów pisz wyłącznie po angielsku.
- Przed wygenerowaniem dużego fragmentu kodu podaj krótki plan zmian (jakie pliki zostaną utworzone lub zmodyfikowane).
- Przy propozycjach w czacie zwracaj tylko zmienione fragmenty klas z wyraźnym oznaczeniem miejsca wklejenia, chyba że wyraźnie proszę o pełny plik.
- Nie modyfikuj plików `build.gradle`, `gradle/libs.versions.toml` ani `AndroidManifest.xml` bez wyraźnego polecenia.
