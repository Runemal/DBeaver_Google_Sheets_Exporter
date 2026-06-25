# DBeaver Google Sheets Exporter

This plugin adds a `Google Sheets` export processor to DBeaver Data Transfer.

It can:

- Export result sets to an existing Google spreadsheet.
- Create a new spreadsheet and export into it.
- Create the target sheet tab if it does not exist.
- Share a newly created spreadsheet with an editor email.
- Enable editor access for anyone with the link.
- Authenticate with either an OAuth access token or a Google service account JSON key file.
- Optionally read SQL from a Google Sheets cell, execute it in the current DBeaver connection, and export the query result.

The SQL-from-Sheets feature is disabled by default and requires an explicit risk confirmation.

## Install a built plugin

Use the ready-to-install update-site ZIP:

```text
release/com.runemal.dbeaver.googlesheets.repository-0.1.9-SNAPSHOT.zip
```

In DBeaver:

```text
Help -> Install New Software... -> Add... -> Archive...
```

Select the ZIP, choose `DBeaver Google Sheets Exporter`, finish the wizard, and restart DBeaver.

If DBeaver shows `Contact all update sites during install to find required software`, keep it enabled for normal official DBeaver builds. If a distro-packaged Linux DBeaver tries to resolve unrelated old Eclipse artifacts and fails, retry with that checkbox disabled.

### If Archive installation hangs or fails

Check the DBeaver log:

```text
<DBeaverData>/workspace6/.metadata/.log
```

If the log contains errors like:

```text
No repository found containing: osgi.bundle,com.github.jsqlparser,...
No repository found containing: osgi.bundle,org.w3c.dom.svg,...
No repository found containing: osgi.bundle,com.ibm.icu.base,...
```

the plugin ZIP is not the failing dependency. It means the current DBeaver p2 installer is trying to re-collect the already installed DBeaver/Eclipse runtime from the plugin archive. This can happen with some distro-packaged Linux DBeaver builds where the application is installed by the OS package manager and `/etc/dbeaver/bundles.info`, while a complete base DBeaver p2 repository is not available.

Recommended actions:

- For Windows and normal team installs, use the official DBeaver build from the DBeaver website, then install this ZIP through `Help -> Install New Software... -> Archive...`.
- On affected Linux packages, use `scripts/install-system-dev.sh` for local development.
- Before retrying the UI path, remove older plugin install attempts from `Help -> About DBeaver -> Installation Details -> Installed Software`, if DBeaver can open that window.
- If an incorrect path such as `dist/` was added earlier, remove it from `Available Software Sites`.
- If DBeaver offers `Contact all update sites during install to find required software`, retry with that checkbox disabled.

## Google setup

For service account authentication:

1. Create a Google Cloud service account.
2. Create and download a JSON key file.
3. Enable Google Sheets API.
4. Enable Google Drive API if you want to create spreadsheets or share permissions.
5. If exporting into an existing spreadsheet, share that spreadsheet with the `client_email` from the JSON key and give it editor access.

For OAuth token authentication:

- Use an access token with `https://www.googleapis.com/auth/spreadsheets`.
- Add `https://www.googleapis.com/auth/drive` when creating new spreadsheets or sharing access.

## Export settings

Core settings:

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

`Write mode: overwrite` clears existing values before writing and writes through a fixed start range instead of append. If the target is a start cell such as `Sheet1!B2`, the plugin clears from `B2` to the right and down to the current bottom-right edge of the sheet. If the target is a bounded range such as `Sheet1!A1:Z1000`, only that range is cleared. If the SQL query is stored on the same sheet, set the output range below or to the right of that cell, for example `Sheet1!A2` or `Sheet1!B1`.

Data source modes:

- `Read SQL from Google Sheets: false`: the plugin does not read SQL from Google Sheets. It exports the current result set already executed/shown by DBeaver.
- `Read SQL from Google Sheets: true`: the plugin reads SQL from `SQL source cell`, executes it in the current DBeaver connection, and exports that SQL result.
- `Create new spreadsheet: true` and `Read SQL from Google Sheets: false`: the plugin creates a new spreadsheet and exports the current DBeaver result set into it. `Spreadsheet ID` can be empty.
- `Create new spreadsheet: true` and `Read SQL from Google Sheets: true`: `Spreadsheet ID` is treated as the source spreadsheet ID for SQL, while the result is exported into the newly created spreadsheet.

Create/share settings:

```text
Create new spreadsheet
New spreadsheet title
Share editor access with email
Anyone with link can edit
```

SQL-from-Sheets settings:

```text
Read SQL from Google Sheets
SQL source cell
SQL security confirmation
```

## Export to an existing spreadsheet

1. Run a query or open a table in DBeaver.
2. Start `Export Data`.
3. Choose `Google Sheets`.
4. Set:

```text
Spreadsheet ID: ID from https://docs.google.com/spreadsheets/d/<ID>/edit
Sheet name or A1 range: Sheet1!A1
Service account JSON file: /path/to/service-account.json
Write mode: append
Create sheet if missing: true
```

Leave `OAuth access token` empty when using a service account JSON file.

## Create a new spreadsheet

Enable:

```text
Create new spreadsheet: true
New spreadsheet title: DBeaver export
```

Optional sharing:

```text
Share editor access with email: user@example.com
Anyone with link can edit: false
```

When `Create new spreadsheet` is enabled, `Spreadsheet ID` can be empty.

If `Create new spreadsheet` and `Read SQL from Google Sheets` are both enabled, `Spreadsheet ID` is used as the source spreadsheet ID for reading SQL. The result is exported into the newly created spreadsheet.

The created spreadsheet URL is written to the local `.googlesheets.log` file selected in the DBeaver export wizard.

If `Share editor access with email` is set, the plugin creates an editor permission through the Google Drive API and sends an email notification. If `Anyone with link can edit` is enabled, the edit link is also written to `.googlesheets.log`.

## Read SQL from Google Sheets

Enable:

```text
Read SQL from Google Sheets: true
SQL source cell: Query!A1
SQL security confirmation: I ACCEPT SQL RISK
```

The plugin reads SQL from the configured cell, executes it in the current DBeaver connection, and exports that result to the configured output sheet/range.

Security warning: SQL read from a spreadsheet may be destructive. It may read, modify, or delete data depending on the permissions of the current database user. The plugin will not run this mode unless the confirmation text is exactly:

```text
I ACCEPT SQL RISK
```

## Build from source

Requirements:

- JDK 21+
- Maven 3.9+
- Network access to DBeaver/Eclipse P2 repositories

Build the update-site ZIP:

```bash
mvn clean verify
```

Output:

```text
repository/target/com.runemal.dbeaver.googlesheets.repository-0.1.9-SNAPSHOT.zip
```

Build only the plugin jar against a local Linux DBeaver installation:

```bash
scripts/build-local.sh
```

Output:

```text
dist/com.runemal.dbeaver.googlesheets_0.1.9.jar
```

## Linux development install

Some Linux DBeaver packages use `/etc/dbeaver/bundles.info`, so copying a jar into `plugins/` is not enough. For local development only:

```bash
scripts/install-system-dev.sh
dbeaver -clean
```

For user distribution, prefer the update-site ZIP and DBeaver UI installation.
