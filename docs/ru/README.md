# DBeaver Google Sheets Exporter

Плагин добавляет формат экспорта `Google Sheets` в мастер Data Transfer DBeaver.

Он умеет:

- Выгружать результат запроса или таблицу в существующий Google Spreadsheet.
- Создавать новый Google Spreadsheet и выгружать данные в него.
- Создавать нужный лист/tab внутри spreadsheet, если его ещё нет.
- Расшаривать созданный spreadsheet на указанный email с правом редактирования.
- Включать доступ на редактирование по ссылке.
- Работать через OAuth access token или JSON-ключ сервисного аккаунта Google.
- Опционально читать SQL-запрос из ячейки Google Sheets, выполнять его в текущем подключении DBeaver и выгружать результат.

Функция чтения SQL из Google Sheets выключена по умолчанию и требует явного подтверждения риска.

## Установка готового плагина

Готовый update-site ZIP:

```text
release/com.runemal.dbeaver.googlesheets.repository-0.1.9-SNAPSHOT.zip
```

В DBeaver:

```text
Help -> Install New Software... -> Add... -> Archive...
```

Выберите ZIP, отметьте `DBeaver Google Sheets Exporter`, завершите установку и перезапустите DBeaver.

Если DBeaver показывает галочку `Contact all update sites during install to find required software`, для обычной официальной сборки DBeaver её можно оставить включённой. Если Linux-пакет DBeaver начинает резолвить посторонние старые Eclipse-артефакты и падает, повторите установку с выключенной галочкой.

### Если установка через Archive зависает или падает

Проверьте лог DBeaver:

```text
<DBeaverData>/workspace6/.metadata/.log
```

Если в логе есть ошибки вида:

```text
No repository found containing: osgi.bundle,com.github.jsqlparser,...
No repository found containing: osgi.bundle,org.w3c.dom.svg,...
No repository found containing: osgi.bundle,com.ibm.icu.base,...
```

это не ошибка ZIP плагина. Это означает, что p2-установщик текущей сборки DBeaver пытается заново собрать уже установленный DBeaver/Eclipse runtime из архива плагина. Такое встречается у некоторых distro-packaged Linux-сборок DBeaver, где приложение установлено через системный пакет и `/etc/dbeaver/bundles.info`, а полноценный p2-репозиторий базового DBeaver недоступен.

Что делать:

- Для Windows и обычной командной установки используйте официальную сборку DBeaver с сайта DBeaver, затем ставьте ZIP через `Help -> Install New Software... -> Archive...`.
- На проблемном Linux-пакете для локальной разработки используйте `scripts/install-system-dev.sh`.
- Перед повторной проверкой через UI удалите старые попытки установки плагина из `Help -> About DBeaver -> Installation Details -> Installed Software`, если DBeaver позволяет открыть это окно.
- Если ранее добавлялся неправильный путь вроде `dist/`, удалите его из списка `Available Software Sites`.
- При наличии галочки `Contact all update sites during install to find required software` попробуйте повторить установку с выключенной галочкой.

## Настройка Google

Для сервисного аккаунта:

1. Создайте service account в Google Cloud.
2. Создайте и скачайте JSON key file.
3. Включите Google Sheets API.
4. Включите Google Drive API, если нужно создавать spreadsheet или выдавать права доступа.
5. Если выгружаете в существующий spreadsheet, расшарьте его на `client_email` из JSON и дайте право `Editor`.

Для OAuth token:

- Нужен access token со scope `https://www.googleapis.com/auth/spreadsheets`.
- Для создания spreadsheet и выдачи прав также нужен scope `https://www.googleapis.com/auth/drive`.

## Настройки экспорта

Основные настройки:

```text
Spreadsheet ID
Sheet name or A1 range
OAuth access token
Service account JSON file
Write mode
Create sheet if missing
Value input option
Include column headers
Format values as displayed
NULL value
Batch size
```

`Write mode: overwrite` очищает существующие значения перед записью и пишет данные через фиксированный стартовый range, а не через append. Если указана стартовая ячейка, например `Sheet1!B2`, очищается область от `B2` вправо и вниз до текущего правого нижнего края листа. Если указан ограниченный диапазон, например `Sheet1!A1:Z1000`, очищается только этот диапазон. Если SQL-запрос хранится на том же листе, указывайте output range ниже или правее этой ячейки, например `Sheet1!A2` или `Sheet1!B1`.

Режимы источника данных:

- `Read SQL from Google Sheets: false`: плагин не читает SQL из Google Sheets. Он выгружает текущий result set, который уже выполняется/показывается в DBeaver.
- `Read SQL from Google Sheets: true`: плагин читает SQL из `SQL source cell`, выполняет его в текущем подключении DBeaver и выгружает результат этого SQL.
- `Create new spreadsheet: true` и `Read SQL from Google Sheets: false`: создаётся новый spreadsheet, и туда выгружается текущий result set из DBeaver. `Spreadsheet ID` можно оставить пустым.
- `Create new spreadsheet: true` и `Read SQL from Google Sheets: true`: `Spreadsheet ID` становится ID исходного spreadsheet, откуда читается SQL, а результат выгружается в новый spreadsheet.

Создание и шаринг:

```text
Create new spreadsheet
New spreadsheet title
Share editor access with email
Anyone with link can edit
```

Чтение SQL из Google Sheets:

```text
Read SQL from Google Sheets
SQL source cell
SQL security confirmation
```

## Выгрузка в существующий spreadsheet

1. Выполните запрос или откройте таблицу в DBeaver.
2. Запустите `Export Data`.
3. Выберите `Google Sheets`.
4. Укажите:

```text
Spreadsheet ID: ID из https://docs.google.com/spreadsheets/d/<ID>/edit
Sheet name or A1 range: Sheet1!A1
Service account JSON file: /path/to/service-account.json
Write mode: append
Create sheet if missing: true
```

Если используете JSON сервисного аккаунта, поле `OAuth access token` оставьте пустым.

## Создание нового spreadsheet

Включите:

```text
Create new spreadsheet: true
New spreadsheet title: DBeaver export
```

Опционально:

```text
Share editor access with email: user@example.com
Anyone with link can edit: false
```

Если включено `Create new spreadsheet`, поле `Spreadsheet ID` можно оставить пустым.

Если одновременно включены `Create new spreadsheet` и `Read SQL from Google Sheets`, поле `Spreadsheet ID` используется как ID исходного spreadsheet, откуда читается SQL. Результат будет выгружен в новый spreadsheet.

Ссылка на созданный spreadsheet записывается в локальный `.googlesheets.log` файл, который DBeaver просит выбрать в мастере экспорта.

Если указано `Share editor access with email`, плагин создаёт editor-permission через Google Drive API и отправляет email-уведомление. Если включено `Anyone with link can edit`, ссылка для редактирования также пишется в `.googlesheets.log`.

## Чтение SQL из Google Sheets

Включите:

```text
Read SQL from Google Sheets: true
SQL source cell: Query!A1
SQL security confirmation: I ACCEPT SQL RISK
```

Плагин прочитает SQL из указанной ячейки, выполнит его в текущем подключении DBeaver и выгрузит результат в указанный лист/range.

Предупреждение безопасности: SQL из spreadsheet может быть вредоносным. Он может читать, изменять или удалять данные в зависимости от прав текущего пользователя БД. Плагин не запустит этот режим без точного текста подтверждения:

```text
I ACCEPT SQL RISK
```

## Сборка из исходников

Требования:

- JDK 21+
- Maven 3.9+
- доступ к DBeaver/Eclipse P2 repositories

Собрать update-site ZIP:

```bash
mvn clean verify
```

Результат:

```text
repository/target/com.runemal.dbeaver.googlesheets.repository-0.1.9-SNAPSHOT.zip
```

Собрать только jar под локальную Linux-установку DBeaver:

```bash
scripts/build-local.sh
```

Результат:

```text
dist/com.runemal.dbeaver.googlesheets_0.1.9.jar
```

## Локальная dev-установка на Linux

Некоторые Linux-пакеты DBeaver используют `/etc/dbeaver/bundles.info`, поэтому простого копирования jar в `plugins/` недостаточно. Только для локальной разработки:

```bash
scripts/install-system-dev.sh
dbeaver -clean
```

Для пользователей и команды предпочтителен update-site ZIP и установка через интерфейс DBeaver.
