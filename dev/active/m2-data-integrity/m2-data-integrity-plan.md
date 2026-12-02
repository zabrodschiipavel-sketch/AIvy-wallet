# M2 — Stage 1 data integrity + upstream API 36 → v0.2.0

Обновлено: 2026-11-30

## Цель и критерий «сделано»

Закрыть Stage 1 «data integrity» из `docs/ROADMAP.md` (кроме process-death drafts — перенесены в M3) и влить отложенный upstream API-36 (`756f129b4` + `eb08c930c`). Выпустить **v0.2.0**.

M2 сделан, когда одновременно:
1. Все задачи фаз 1–6 из `m2-data-integrity-tasks.md` отмечены, у каждой зафиксированы команда, exit code и число тестов в `docs/IMPLEMENTATION_STATUS.md`.
2. `gradle/libs.versions.toml`: `version-name = "0.2.0"`, `version-code = "209"`.
3. Quality (push) на SHA main зелёный (все джобы, включая API 28/35 и screenshot-сьют).
4. `internal_release.yml` (workflow_dispatch, `run_id` + `head_sha` этого Quality) подписал APK тем же ключом (`IVY_SIGNING_*`) и создал draft release v0.2.0; `apksigner verify --print-certs` даёт тот же SHA-256 сертификата, что у v0.1.0.
5. Обновление **поверх установленного v0.1.0** (`adb install -r`) на заполненных данных: строки всех таблиц совпадают до/после (кроме ожидаемой миграции), приложение стартует офлайн; smoke на телефоне (Android 16) пройден.
6. ROADMAP: Stage 1 → Done (с оговоркой про drafts → M3), строка API-36 закрыта.

## Текущее состояние (main @ `e69015aa1`)

- Версия: `gradle/libs.versions.toml:21-22` → `0.1.0` / `208`; app читает в `app/build.gradle.kts:20-21`.
- Room schema **131** (`shared/data/core/src/main/java/com/ivy/data/db/IvyRoomDatabase.kt:85`, схемы в `shared/data/core/schemas/...IvyRoomDatabase/131.json`).
- Бэкап: `shared/data/core/src/main/java/com/ivy/data/backup/BackupDataUseCase.kt`, `BackupMergePlanner.kt` — merge по UUID, tombstones (`83dfa84a2`), физически отсутствующие ссылки **валят** восстановление.
- Офлайн-ремонт сирот: `scripts/database_audit.py`, `scripts/audit_database.py` (+ тесты) — только для разработчика, ручная передача копии БД.
- Архив счетов: патч `e91fa22f6` (AccountsTab, AccountCreator, AccountModal, EditTransactionVM, EditPlannedVM, `account_archive.xml`) **не в main**; написан до confirmed-result API (`f97ea3eb1`).
- Recurrence: `temp/legacy-code/.../deprecated/logic/PlannedPaymentsGenerator.kt`, `PlannedPaymentRuleEntity.kt`, `feature/planned-payments/.../RecurringRule.kt`. Идентичность инстанса (rule + scheduled date) не хранится.
- CSV: `feature/import-data/.../csv/domain/CSVImporterV2.kt` (+ `CSVImporterV2Test.kt`), legacy `temp/legacy-code/.../csv/CSVImporter.kt`. Атомарности и идемпотентности повторного импорта нет.
- Upstream API-36: 15 файлов, конфликты `gradle/libs.versions.toml`, `CustomerJourneyCardsProvider.kt`; ревью нужно `app/build.gradle.kts`, `RootActivity.kt`, виджеты.
- CI: `.github/workflows/quality.yml` (`testDebugUnitTest detekt verifyPaparazziDebug`, `lintRelease`, `assembleRelease -PivyUnsignedRelease=true`, Compose-gate), `internal_release.yml` (dispatch с `run_id`, `head_sha`).

## Фазы

Каждая фаза = отдельная ветка + PR в `zabrodschiipavel-sketch/AIvy-wallet` (body с разделом «Closes N/A»), merge только при зелёном Quality PR. Шаги ≤1 дня.

### Фаза 1 — upstream API 36 (M, 1–2 дня)
Первой: дальше всё тестируется на итоговом тулчейне (AGP 8.10.1, compileSdk 36).
- 1.1 cherry-pick `756f129b4`, `eb08c930c` в ветку `upstream/api36`, разрешить 2 конфликта (сохранить удаление poll в `CustomerJourneyCardsProvider.kt`, наш `applicationId`, signing/quality конфиг). Приёмка: `./gradlew assembleDemo assembleRelease -PivyUnsignedRelease=true` exit 0; `git grep -n "firebase\|play.review"` в изменённых файлах пусто.
- 1.2 полный локальный прогон: `./gradlew testDebugUnitTest detekt verifyPaparazziDebug --continue` + `lintRelease` + `python scripts/quality.py lint build/reports/lint/lint.xml`. Приёмка: 0 failures; lint-baseline изменён только upstream-строками.
- 1.3 устройства: Back с модалкой/клавиатурой/блокировкой, bottom sheets, тапы виджетов на fresh install и после апгрейда с v0.1.0 (API 35 AVD + телефон Android 16). Приёмка: чек-лист в `outputs/api36-<sha>/` + PR Quality зелёный.

### Фаза 2 — archive-control UI (S, 1 день)
- 2.1 перенести `e91fa22f6` на confirmed-result API: архив/разархив через ожидаемый результат сохранения, ошибка оставляет черновик, селекторы новых операций скрывают архивные счета, история сохраняется. Приёмка: `./gradlew :temp:legacy-code:testDebugUnitTest --tests '*AccountCreatorTest*' :feature:accounts:testDebugUnitTest` зелёные; новые кейсы: архив счёта со ссылками, разархив, отказ при ошибке БД.
- 2.2 Room-тест на API 28: архивирование referenced-счёта не трогает транзакции/баланс. Приёмка: `:shared:data:core:connectedDebugAndroidTest` (или `:app:...` где живут Room-тесты) 0 failures.

### Фаза 3 — reviewed recovery для бэкапов с отсутствующими ссылками (L, 3 шага)
- 3.1 чистый планировщик `BackupRecoveryPlanner` в `shared/data/core/.../backup/`: по payload строит отчёт (какие связи ссылаются на физически отсутствующие owner/tag), ничего не удаляет; неизвестная ссылка ≠ удаление. Логику сверить с `scripts/database_audit.py`. Приёмка: JVM-тесты `:shared:data:core:testDebugUnitTest --tests '*BackupRecovery*'`, ≥8 кейсов (валидная связь сохраняется, двусмысленная — ошибка, tombstone ≠ orphan).
- 3.2 применение: перед ремонтом — обязательный prior backup (файл, хеш), затем одна Room-транзакция импорта с исключением ровно одобренных связей. Приёмка: Room-тесты — пустая целевая БД, повторный импорт = identical merge, сбой посередине → БД без изменений.
- 3.3 UI превью (список проблемных связей, «Создать резервную копию и восстановить» / «Отмена») в `feature/import-data`. Приёмка: Paparazzi-снапшот + ручной сценарий на AVD с синтетическим бэкапом из `outputs/backup-tombstones-83dfa84a2/`; ROADMAP-строка «Reviewed application recovery» закрыта, ручной handoff удалён из документации.

### Фаза 4 — recurrence instance identity (L, 2 шага)
- 4.1 миграция 131→132: у сгенерированных транзакций `recurringRuleId` + `scheduledDate` + уникальный индекс; бэкфилл существующих по (ruleId, dateTime). Схема `132.json`, `AutoMigration`/ручная + populated migration test от 106. Приёмка: Room migration-тесты API 28/35 зелёные, `schemas/132.json` закоммичен.
- 4.2 `PlannedPaymentsGenerator`: генерация upsert-by-identity, executed/skipped история переживает регенерацию и правку правила; bulk skip/settle атомарны. Приёмка: JVM + Room тесты (регенерация не дублирует, skipped остаётся skipped, правка правила не трогает прошлые); backup round-trip сохраняет поля (обновить контракт бэкапа, старые бэкапы без полей импортируются).

### Фаза 5 — CSV-импорт: откат и идемпотентность (M, 2 шага)
- 5.1 все записи `CSVImporterV2` в одной Room-транзакции; при ошибке — ноль записей и честный результат (не «0 imported»). Приёмка: `:feature:import-data:testDebugUnitTest` + Room-тест с инъекцией сбоя на N-й строке.
- 5.2 повторный импорт того же файла не создаёт дубликатов: детерминированный UUID из (источник, хеш нормализованной строки, порядковый номер дубля) → insert-or-skip. Приёмка: тест «импорт ×2 = те же строки», отчёт «пропущено N дублей».

### Фаза 6 — durable command identity + commit-return cancellation (M, 2 шага)
- 6.1 commandId = UUID сущности, выданный при создании черновика и хранимый в `SavedStateHandle`; запись — insert-if-absent по этому UUID в транзакционных DAO (account/loan/record/transaction/planned). Приёмка: Room-тесты «двойная отправка одного commandId → одна строка» для каждого из 5 типов.
- 6.2 commit-return: запись идёт в application-scope/`NonCancellable`, ViewModel только ждёт результат; отмена после коммита не теряет результат и не повторяет запись. Приёмка: JVM-тесты с `TestScope` (отмена между commit и return), Detekt.

### Фаза 7 — выпуск v0.2.0 (S, 1 день)
- 7.1 bump `0.2.0`/`209`, обновить ROADMAP/IMPLEMENTATION_STATUS, PR → main, Quality (push) зелёный.
- 7.2 `gh workflow run internal_release.yml -f run_id=<id> -f head_sha=<sha>` → draft v0.2.0; скачать APK, `apksigner verify --print-certs` = SHA-256 сертификата v0.1.0. Приёмка: совпадение сертификатов, versionCode 209 в `aapt2 dump badging`.
- 7.3 upgrade-тест подписанным APK (unsigned candidate поверх подписанного v0.1.0 не встанет): AVD с v0.1.0 из release + демо-данные + импорт Ivy-бэкапа → дамп таблиц → `adb install -r` draft-APK → дамп. Приёмка: строки совпадают кроме новых колонок миграции 132; затем то же на телефоне, smoke, publish draft.

## Риски

| Риск | Что делать |
|---|---|
| AGP 8.10.1/SDK 36 ломает Paparazzi/lint/Compose-gate | Не трогать пороги; обновить baseline только upstream-строками; если >1 дня — отложить фазу 1 в конец M2 и выпускать v0.2.0 без неё (решение фиксировать в context) |
| Миграция 132 ломает старые БД / бэкапы | Populated migration fixtures от 106; бэкфилл только неразрушающий; без `fallbackToDestructiveMigration`; при провале — фаза 4 уходит в M3, остальное релизится |
| Ремонт бэкапа удаляет нужное | Только явно одобренные связи, prior backup обязателен, неизвестная ссылка — ошибка |
| Детерминированный UUID CSV конфликтует с реальными | Отдельный namespace (UUIDv5), тест коллизий |
| Подпись v0.2.0 не совпадает с v0.1.0 → апдейт невозможен | Проверка сертификата до publish; ключ только из `C:\Users\pavel\.secrets\aivy-wallet`/GitHub Secrets, никогда в логах |
| Делегат «объявил успех» | Stage закрывается только по зафиксированным командам/exit code после интеграции |

## Объём

| Фаза | Размер |
|---|---|
| 1 API 36 | M |
| 2 Archive UI | S |
| 3 Recovery | L |
| 4 Recurrence | L |
| 5 CSV | M |
| 6 Command identity | M |
| 7 Release | S |
| Итого | ≈ 13–15 рабочих шагов |
