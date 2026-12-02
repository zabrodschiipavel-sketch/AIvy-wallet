# M2 data integrity — задачи

Обновлено: 2026-11-30

Исполнитель в скобках: **codex** = `delegate.js codex exec` (ревью pi flash), **pi** = `delegate.js pi` qwen3.8-flash (ревью codex low), **я** = делаю сам. Каждая фаза — отдельный PR с «Closes N/A».

## Фаза 1 — upstream API 36 ⏳
- [ ] 1.1 (codex, medium) cherry-pick `756f129b4`+`eb08c930c` в `upstream/api36`, конфликты `libs.versions.toml`/`CustomerJourneyCardsProvider.kt` в пользу форка — приёмка: `./gradlew assembleDemo assembleRelease -PivyUnsignedRelease=true` exit 0, нет Firebase/Play Review
- [ ] 1.2 (codex) полный прогон `./gradlew testDebugUnitTest detekt verifyPaparazziDebug --continue` + `lintRelease` + `python scripts/quality.py lint build/reports/lint/lint.xml` — приёмка: 0 failures, baseline только upstream-строки
- [ ] 1.3 (я + AVD/телефон) Back/модалки/клавиатура/lock, sheets, виджеты (fresh + апгрейд) — приёмка: чек-лист в `outputs/api36-<sha>/`, PR Quality зелёный, merge

## Фаза 2 — archive-control UI ⏳
- [ ] 2.1 (codex) перенос `e91fa22f6` на confirmed-result API — приёмка: `./gradlew :temp:legacy-code:testDebugUnitTest --tests '*AccountCreatorTest*' :feature:accounts:testDebugUnitTest` зелёные, новые кейсы archive/unarchive/ошибка
- [ ] 2.2 (pi) Room-тест: архив referenced-счёта сохраняет транзакции и баланс — приёмка: connected Room-тесты API 28 0 failures; PR Quality зелёный

## Фаза 3 — reviewed backup recovery ⏳
- [ ] 3.1 (codex) `BackupRecoveryPlanner` (чистый отчёт, без удаления) — приёмка: `:shared:data:core:testDebugUnitTest --tests '*BackupRecovery*'` ≥8 кейсов зелёные
- [ ] 3.2 (codex high; дифф читаю сам) apply: prior backup + одна Room-транзакция — приёмка: Room-тесты пустая БД / повтор = identical merge / сбой → БД без изменений, API 28+35
- [ ] 3.3 (codex; снапшоты pi) UI превью в `feature/import-data` — приёмка: Paparazzi-снапшот, ручной сценарий на AVD, строка ROADMAP закрыта

## Фаза 4 — recurrence instance identity ⏳
- [ ] 4.1 (codex high; дифф читаю сам) миграция 131→132 (`recurringRuleId`+`scheduledDate`, unique index, бэкфилл) — приёмка: `schemas/132.json`, populated migration-тесты от 106 на API 28+35
- [ ] 4.2 (codex high) `PlannedPaymentsGenerator` upsert-by-identity, атомарные bulk skip/settle, поля в бэкапе — приёмка: JVM+Room тесты «регенерация без дублей, skipped сохраняется», старый бэкап импортируется

## Фаза 5 — CSV откат и идемпотентность ⏳
- [ ] 5.1 (codex) `CSVImporterV2` в одной транзакции — приёмка: `:feature:import-data:testDebugUnitTest` + Room-тест сбоя на N-й строке → 0 записей
- [ ] 5.2 (codex) UUIDv5 из нормализованной строки, insert-or-skip — приёмка: тест «импорт ×2 = те же строки», отчёт о пропущенных дублях

## Фаза 6 — command identity + commit-return ⏳
- [ ] 6.1 (codex) commandId = UUID в `SavedStateHandle`, insert-if-absent для account/loan/record/transaction/planned — приёмка: Room-тесты «двойная отправка → одна строка» ×5
- [ ] 6.2 (codex) запись в application-scope/`NonCancellable` — приёмка: JVM-тесты отмены между commit и return, Detekt зелёный

## Фаза 7 — выпуск v0.2.0 ⏳
- [ ] 7.1 (pi — доки; я — bump) `0.2.0`/`209`, ROADMAP Stage 1 → Done, IMPLEMENTATION_STATUS — приёмка: PR merged, Quality (push) на main зелёный
- [ ] 7.2 (я) `gh workflow run internal_release.yml -f run_id=<id> -f head_sha=<sha>` — приёмка: draft v0.2.0, `apksigner verify --print-certs` = сертификат v0.1.0, versionCode 209
- [ ] 7.3 (я) upgrade поверх v0.1.0 на AVD (дамп до/после) и телефоне, smoke, publish — приёмка: строки совпадают кроме колонок миграции 132, релиз опубликован

## Перенесено в M3
- process-death drafts (Stage 3 lifecycle, SavedState + AndroidX nav)
