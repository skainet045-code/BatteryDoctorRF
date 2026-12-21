# Постоянный ключ подписи для RuStore

Для первой публикации используйте **APK с собственным RSA-сертификатом**. RuStore принимает APK, подписанный цифровым сертификатом. Один и тот же keystore и alias нужно сохранять для всех будущих обновлений приложения.

## 1. Создать ключ на своём компьютере

Установите JDK 17 или новее. Создайте отдельную защищённую папку, не внутри репозитория:

- Windows: `%USERPROFILE%\\Documents\\AndroidSigning\\`
- macOS/Linux: `~/AndroidSigning/`

В терминале выполните (команда запросит пароли интерактивно):

```bash
keytool -genkeypair -v \
  -keystore doctor-akb-rustore.jks \
  -alias doctor-akb-release \
  -keyalg RSA -keysize 3072 \
  -sigalg SHA256withRSA -validity 36500
```

Используйте уникальные длинные пароли для keystore и ключа. Запишите alias и оба пароля в менеджер паролей. Не присылайте их в чат и не добавляйте keystore в Git.

Проверьте сертификат:

```bash
keytool -list -v -keystore doctor-akb-rustore.jks -alias doctor-akb-release
```

Сохраните резервные копии файла `doctor-akb-rustore.jks` на двух независимых защищённых носителях. Потеря ключа может лишить возможности выпускать совместимые обновления.

## 2. Подготовить значение для GitHub Secret

Linux/macOS:

```bash
base64 < doctor-akb-rustore.jks | tr -d '\\n' > doctor-akb-rustore.jks.base64
```

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\\doctor-akb-rustore.jks")) | Set-Content -NoNewline doctor-akb-rustore.jks.base64
```

Откройте файл `doctor-akb-rustore.jks.base64` локально и скопируйте его содержимое в GitHub Secret. После настройки удалите временный base64-файл и очистите буфер обмена.

## 3. Добавить GitHub Actions Secrets

В репозитории откройте **Settings → Secrets and variables → Actions → New repository secret** и создайте все четыре секрета:

| Secret | Значение |
|---|---|
| `RUSTORE_KEYSTORE_BASE64` | Полное Base64-содержимое keystore |
| `RUSTORE_STORE_PASSWORD` | Пароль keystore |
| `RUSTORE_KEY_ALIAS` | `doctor-akb-release` |
| `RUSTORE_KEY_PASSWORD` | Пароль ключа |

Workflow проверяет комплектность секретов и alias, собирает Release APK, затем проверяет APK через `apksigner` и сохраняет отпечаток сертификата в артефакте CI. Если секреты не заданы, сборка явно помечается как unsigned и не предназначена для публикации.

## 4. Выпустить сборку

После добавления секретов запустите **Actions → Android CI → Run workflow** на ветке `main` (или дождитесь CI после merge). В успешном запуске скачайте артефакт `doctor-akb-release-…`.

Проверьте `release-signing-status.txt`: там должно быть `signed`. В `release-signature.txt` сохраните SHA-256 отпечаток сертификата вместе с документацией релиза. Загрузите `app-release.apk` в RuStore Console.

## Важно

- Не меняйте keystore, alias и пароли для следующих выпусков.
- Не храните приватный ключ в GitHub repository, issue, pull request, переписке или обычном облачном диске без шифрования.
- Этот workflow выпускает **подписанный APK**. Для AAB в RuStore отдельно загружаются подпись приложения и сертификат upload key; это другой процесс, описанный в официальной инструкции RuStore.
