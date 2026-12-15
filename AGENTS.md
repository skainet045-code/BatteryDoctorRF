# AGENTS.md — «Доктор АКБ и Зарядки»

## Product rules
- Никакого скрытого функционала, аналитики, рекламы, трекеров, сбора персональных данных или сетевых запросов без отдельного явного согласования.
- Фоновый мониторинг включается только явным действием пользователя, показывает постоянное foreground-уведомление и имеет доступную кнопку остановки.
- Не выдавать расчёт за измерение USB-мощности. Без внешнего USB-тестера приложение показывает оценку на стороне аккумулятора (напряжение батареи × ток батареи).
- Не подставлять нули или синтетические значения вместо недоступных показаний датчиков. Показывать «—» / «Нет данных».
- Нормализовать ток до мА, знак — по статусу батареи; сохранить ручные настройки единиц и инверсии для OEM-прошивок.
- Температуру читать из ACTION_BATTERY_CHANGED; цвета: зелёный <36°C, жёлтый 36–41°C, красный >41°C.
- PowerProfile reflection использовать только как необязательную подсказку; ручной ввод проектной ёмкости обязателен как fallback.
- Не включать режим двухъячеечной батареи ×2 автоматически. Системное значение около половины проектной ёмкости является лишь подсказкой.
- Хранить историю и настройки локально; экспортировать только после нажатия пользователем.

## Android
- Kotlin DSL, Kotlin, Jetpack Compose Material 3, minSdk 26.
- Учитывать разрешения, ограничения foreground services и уведомлений каждой версии Android.
- Виджет Glance 2×1 открывает приложение при нажатии. Не обещать обновление каждую секунду: частота периодического обновления виджетов ограничена ОС.
- Учитывать энергосбережение Xiaomi/HyperOS, Samsung и Realme/OPPO. Не обещать гарантированное выполнение после force-stop или принудительного ограничения ОС.
- Не хранить ключи подписи, пароли, keystore, токены или local.properties в Git. Подпись CI получает только через GitHub Secrets.
- Для последующих выпусков RuStore сохранять согласованный сертификат подписи.

## Quality gates
- Перед изменением расчётов добавлять/менять unit-тесты в app/src/test.
- Запускать ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug.
- Выполнять assembleRelease; без ключей подписи явно помечать APK как unsigned.
- Проверять поведение датчиков, виджета, фоновых сигналов и истории на физических устройствах; unit-тесты/эмулятор не заменяют OEM-проверку.
- Никаких фиктивных демо-цифр или статусов, имитирующих реальные датчики/уведомления.
## Mandatory project continuity workflow
- At the start of every task, read PROJECT_STATUS.md before inspecting or changing implementation files. Treat it as the current source of truth for project context and next steps.
- At the end of every task, update PROJECT_STATUS.md in the same commit with the work completed, current build/test status, known blockers, and one clearly stated next step. Do not leave the status stale.
- Before considering a task complete, run ./gradlew :app:assembleDebug :app:testDebugUnitTest. If local execution is unavailable, ensure GitHub Actions runs these exact tasks on the committed revision and record the run URL and outcome in PROJECT_STATUS.md.
- Preserve a 100% Russian user interface: all user-visible strings, labels, dialogs, notifications, accessibility descriptions, and errors must be in Russian.
- Product identity: commercial Android application «Доктор АКБ и Зарядки», intended for distribution through RuStore. Core stack: Kotlin, Jetpack Compose, Material 3. Keep product and release decisions compatible with RuStore requirements.
