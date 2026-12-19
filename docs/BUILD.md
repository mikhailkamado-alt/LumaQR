# Сборка и проверки

Для Linux и macOS используйте `./gradlew`, для Windows — `gradlew.bat`. Параметры SDK и Gradle Wrapper заданы в проекте.

## Сборка без Gradle

Для локальной сборки укажите Android SDK с Platform 35 и Build Tools 35.0.0. Скриптам нужны Bash, Python 3 и JDK. JAR ZXing 3.5.3 включён в подготовленный проект. По умолчанию скрипт создаёт выровненный APK без подписи в `build/local/aligned.apk`.

```bash
export ANDROID_HOME="/путь/к/Android/Sdk"
bash test.sh
bash build-apk.sh
```

Для Black используйте `bash build-apk.sh --alongside`. Файл появится в `build/alongside/aligned.apk`. В Gradle этому выпуску соответствует `./gradlew -PlumaSideBySide :app:assembleRelease`.

Чтобы подписать собственную сборку, задайте `LUMA_KEYSTORE` и `LUMA_PASSWORD` вне репозитория. Файл ключа и пароль храните отдельно.

APK Gradle без подписи находится в `app/build/outputs/apk/release/`. Оригинальные подписанные файлы выпуска распространяются отдельно.

## Версия 1.2.1
Для обновления обычной версии используйте только пакет app.luma.qr, versionCode 4.
Не добавляйте ключ или пароль в ZIP либо репозиторий. При отсутствии оригинального ключа выпустить обновление, сохраняющее данные установленного приложения, невозможно.

Проверки:
```bash
./test.sh
./tests/check-r8.sh
# После подписи в build/local/LumaQR.apk:
python3 tests/check-apk.py
```
