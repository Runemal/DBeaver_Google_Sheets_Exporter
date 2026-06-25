# DBeaver Google Sheets Exporter

English documentation: [docs/en/README.md](docs/en/README.md)

Документация на русском: [docs/ru/README.md](docs/ru/README.md)

## Ready-to-install plugin

Installable DBeaver update-site ZIP:

```text
release/com.runemal.dbeaver.googlesheets.repository-0.1.9-SNAPSHOT.zip
```

Install it in DBeaver:

```text
Help -> Install New Software... -> Add... -> Archive...
```

Select the ZIP above, choose `DBeaver Google Sheets Exporter`, finish the wizard, and restart DBeaver.

## Source layout

```text
bundles/com.runemal.dbeaver.googlesheets/        OSGi plugin source
features/com.runemal.dbeaver.googlesheets.feature/  Eclipse feature
repository/                                      P2 update-site packaging
release/                                         Built installable artifacts
scripts/                                         Local Linux development helpers
```

## Version

Current plugin version: `0.1.9`.
