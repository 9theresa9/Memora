# MySQL storage design

Use genuine MySQL 8.4 LTS for the private Vue/Spring Boot archive. Preserve authentication, CSRF, owner isolation, date precision, idempotency, optimistic locking, sanitized photos (8 MiB each, six per entry), all existing content, and legacy H2 rollback.

MySQL is the production default, with Connector/J and MySQL-specific Flyway migrations. Existing H2 Flyway scripts and history stay unchanged under an explicit legacy profile. SQL ordering is portable; application timestamps are UTC with microsecond database precision. Text uses utf8mb4 binary collation, text fields support Chinese/emoji, and photos use MEDIUMBLOB. No real data is deleted or migrated automatically.

Full backups are private, versioned logical archives containing all application rows (including account hashes, trash, versions, tokens, timestamps and photos). Restore validates checksum, format and table structure, and imports transactionally only into an empty, independently migrated target; it never overwrites data. A dry-run validates without writes. Legacy H2 can explicitly export the same logical format for import into a fresh MySQL target; retain its original database and old application for rollback. Existing H2 physical backup remains available.

Use only synthetic local data for actual MySQL integration verification. Never expose a database port publicly, commit credentials, touch a real server, or push to GitHub.
