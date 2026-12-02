# M2 data integrity — контекст

Обновлено: 2026-11-30

## ПРОГРЕСС (2026-11-30)

- **Сделано:** план M2 составлен (этот каталог). M1 закрыт: v0.1.0 (`com.pavel.wallet`, code 208) опубликован, Quality на main зелёный.
- **В работе:** ничего; следующий шаг — фаза 1.1 (cherry-pick upstream API 36).
- **Блокеры:** нет.

## Ключевые файлы

- `docs/ROADMAP.md` — стадии, execution order, таблица Next bounded tasks (строки API-36 и Reviewed recovery).
- `docs/IMPLEMENTATION_STATUS.md` — журнал прогонов: SHA, команда, exit, число тестов. Каждую закрытую задачу записывать сюда.
- `gradle/libs.versions.toml:21-22` — `version-name`/`version-code`.
- `shared/data/core/src/main/java/com/ivy/data/db/IvyRoomDatabase.kt:85` — Room `version = 131`.
- `shared/data/core/schemas/com.ivy.data.db.IvyRoomDatabase/` — экспорт схем, нужен `132.json` после фазы 4.
- `shared/data/core/src/main/java/com/ivy/data/backup/BackupDataUseCase.kt` — импорт/экспорт бэкапа.
- `shared/data/core/src/main/java/com/ivy/data/backup/BackupMergePlanner.kt` — чистый merge-планировщик (UUID, конфликты до записи).
- `scripts/database_audit.py`, `scripts/audit_database.py` — офлайн-аудит/ремонт сирот (эталон логики для фазы 3).
- `temp/legacy-code/src/main/java/com/ivy/legacy/domain/deprecated/logic/PlannedPaymentsGenerator.kt` — генерация повторяющихся платежей.
- `shared/data/core/src/main/java/com/ivy/data/db/entity/PlannedPaymentRuleEntity.kt` — правило.
- `feature/import-data/src/main/java/com/ivy/importdata/csv/domain/CSVImporterV2.kt` — CSV-импорт.
- `temp/legacy-code/.../deprecated/logic/AccountCreator.kt`, `.../modal/edit/AccountModal.kt` — места патча `e91fa22f6`.
- `.github/workflows/quality.yml` — CI-гейт; `.github/workflows/internal_release.yml` — подпись+draft по `run_id`/`head_sha`.

## Решения и почему

- **API 36 — первой фазой.** Тулчейн (AGP 8.10.1, compileSdk 36) меняет lint/Paparazzi; если влить в конце, все тесты фаз 2–6 придётся перепроверять. Отдельный PR, как требует ROADMAP.
- **cherry-pick, а не merge upstream-ветки.** Нужны только два коммита; merge притянет Firebase/poll, которые форк удалил.
- **`e91fa22f6` не мержить как есть**, а переписать на confirmed-result API (`f97ea3eb1`): патч старше и использует fire-and-forget сохранение.
- **Process-death drafts → M3.** Это Stage 3 lifecycle (SavedState/AndroidX nav); в M2 только commandId в `SavedStateHandle`, чего хватает для идемпотентности.
- **commandId = UUID сущности, без таблицы журнала команд.** Все сущности уже идентифицируются UUID; insert-if-absent даёт идемпотентность без новой схемы.
- **Recurrence identity в колонках транзакции + уникальный индекс** (ROADMAP Data contracts: «rule + scheduled date; executed/skipped history survives regeneration»).
- **CSV: детерминированный UUIDv5** из нормализованной строки — повторный импорт становится merge без отдельного реестра импортов.
- **Ремонт бэкапа никогда не выводит удаление из неизвестной ссылки**; prior backup обязателен (контракт ROADMAP).
- **Маршрутизация (CLAUDE.md, lead-manager):** код фаз 1–6 → `codex` exec (medium; 3.2/4.1/4.2 — high), ревью `pi` flash. Тесты-шаблоны, снапшоты, правка `IMPLEMENTATION_STATUS.md` → `pi` qwen3.8-flash, ревью `codex --effort low`. Миграция 132 и ремонт бэкапа — дополнительно читаю дифф сам (целостность данных). Подпись/секреты/релиз (7.2–7.3) — только я, ключи никогда не передаются делегатам. По AGENTS.md: не использовать `gpt-6-sol`/`gpt-6.1-sol` через MCP Harness.

## Ограничения и грабли

- Пуш: `GH_TOKEN=$(gh auth token --user zabrodschiipavel-sketch)`; дефолтный gh-аккаунт другой.
- PR body обязан содержать раздел «Closes N/A» (`pr_description.yml`).
- Quality (push) на main собирает unsigned candidate; `internal_release.yml` принимает только `run_id` успешного Quality и точный 40-символьный `head_sha`.
- Unsigned/debug APK не ставится поверх подписанного v0.1.0 — upgrade-тест только подписанным draft-APK.
- Room-тесты гонять на API 28 и 35; API 35 в CI иногда падает на KVM preflight до тестов — это не зелёный прогон.
- Полный локальный прогон ~40–70 мин; Compose-gate требует `-Pkotlin.incremental=false --no-configuration-cache`.
- Скриншот-тесты: пороги и baselines не трогать; новые goldens — только с ревью-манифестом (`docs/quality/screenshot-review-*.json`).
- Вывод bash в этой среде режется хуком scrim — длинные файлы читать Read с offset.

## Как продолжить с нуля

1. Прочитать этот файл и `m2-data-integrity-tasks.md`, найти первую `- [ ]`.
2. `git fetch && git status` — убедиться, что main чистый и совпадает с origin; создать ветку под фазу.
3. `node ~/.claude/bin/quota.js` → выбрать исполнителя по таблице выше; таск-файл в scratchpad, `node ~/.claude/bin/delegate.js codex exec "<repo>" <task>`.
4. Ревью другим движком (`delegate.js pi review ...`), прогнать приёмочную команду задачи самому, записать результат в `docs/IMPLEMENTATION_STATUS.md`.
5. Отметить задачу, обновить ПРОГРЕСС (`/dev-docs-update`).
