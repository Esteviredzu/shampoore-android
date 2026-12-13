# shampoore-android

Android-клиент для [shampoore](https://github.com/Esteviredzu/shampoore).

## Сборка

Исходный код Go-ядра подключён в папку `core/` как git-сабмодуль на фиксированном коммите. При сборке проекта Gradle проверяет изменения в `core/` и при необходимости компилирует пакет `./mobile` через `gomobile bind` в `app/build/shampoore-aar/shampoore.aar`.

Чтобы обновить сабмодуль ядра до последнего коммита из основного репозитория:

```bash
git submodule update --remote core
```

## Быстрый старт

1. Установите **Go**, **Android NDK** и **gomobile** (`go install golang.org/x/mobile/cmd/gomobile@latest && ~/go/bin/gomobile init`).
2. Клонируйте репозиторий вместе с сабмодулем ядра:

```bash
git clone --recurse-submodules https://github.com/Esteviredzu/shampoore
```

3. Откройте проект в Android Studio и дождитесь завершения Gradle Sync - во время синхронизации скомпилируется `shampoore.aar`.
4. Подключите смартфон или запустите эмулятор и нажмите **Run**.

## Локальный AAR

Если нужно протестировать свой `shampoore.aar` без пересборки из `core/`, положите файл в `app/libs/shampoore.aar`. Gradle возьмёт локальную копию и пропустит компиляцию ядра. Чтобы вернуться к сборке из исходников, удалите `app/libs/shampoore.aar`.

## Ссылки

- Основной репо: https://github.com/Esteviredzu/shampoore
