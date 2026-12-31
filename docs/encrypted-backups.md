# Encrypted offline snapshots and owner export history

## What is and is not configured

The settings page reports scheduled and offsite system backups as **UNCONFIGURED**, and restore verification as **UNVERIFIED**. This source change does not create a schedule, transmit files, configure storage, retain an encryption key, or establish a successful restore of a real installation.

The normal authenticated export endpoint contains only the current owner's readable content, photos, and active draft text. It excludes account credentials and other owners' data. Export history means **completed ZIP generation**. It does not prove that a browser received or saved the file, that the file is stored offsite, or that it can restore the database. No HTTP endpoint provides full administrator snapshots or password hashes.

## Administrator commands

Stop the web application and use a trusted interactive terminal on the server. The maintenance entry point disables the web server. Supply database connection settings using the existing protected operator configuration. Do not put passphrases in shell arguments, environment variables, configuration files, scripts, logs, or this repository.

```sh
java -jar target/personal-journal-2.0.0.jar \
  --journal.command=backup-encrypted \
  --journal.backup-path=/private/backups/new-snapshot.jzb

java -jar target/personal-journal-2.0.0.jar \
  --journal.command=verify-encrypted \
  --journal.restore-path=/private/backups/new-snapshot.jzb

java -jar target/personal-journal-2.0.0.jar \
  --journal.command=restore-encrypted \
  --journal.restore-path=/private/backups/new-snapshot.jzb

java -jar target/personal-journal-2.0.0.jar \
  --journal.command=restore-encrypted \
  --journal.restore-path=/private/backups/new-snapshot.jzb \
  --journal.restore-apply=true
```

`backup-encrypted` asks for a passphrase twice. Use a unique strong passphrase of at least 14 characters and keep it separately in your chosen secure storage. The tool does not retain it. Without it the encrypted backup is not recoverable. Restore and verification prompt once. Non-interactive invocation refuses to proceed; there is deliberately no passphrase argument or environment-variable interface.

`verify-encrypted` performs full authentication, inner checksum and semantic validation without writing application content or requiring an empty target. It never restores, even if `journal.restore-apply=true` is present. Restore's default dry-run additionally requires an initialized, **empty target database**, and does not write application content. Only `restore-encrypted --journal.restore-apply=true` performs the existing transactional restore. As with existing maintenance commands, application startup can still validate or migrate the database schema before the command runs. Content verification is not a restore drill; separately perform and inspect a restore rehearsal into a disposable empty database.

The existing plaintext `portable-backup`, H2 `backup`, and `restore` commands remain available. Plaintext administrator snapshots include all owners, account password hashes, and photos and must be kept private. Owner content ZIP exports are not valid full-system restore inputs.

## File safety and format

- Encrypted destinations end in `.jzb`. Existing files and symlinks are never overwritten. Within one JVM, a second writer targeting the same normalized absolute path fails before scanning the database. The reservation ends when the first attempt finishes, including on failure. Separate processes can still do duplicate work. A hard-link publication makes a completed result visible atomically and fails if another file wins the destination race. The tool does not promise crash-durable publication or perform a filesystem sync.
- The filesystem must support POSIX permissions. Temporary directories are created with `0700` and temporary/final files with `0600`. Temp plaintext is removed after normal success or failure. A forced process kill or host crash can leave private temporary files; operators should inspect their private backup directory and configured temporary directory after a crash. File deletion is not a promise of physical secure erasure.
- One standard AES-256-GCM operation authenticates the complete envelope. PBKDF2-HMAC-SHA256 uses 600,000 iterations, an independently random 16-byte salt, a random 12-byte nonce and a 128-bit authentication tag. Header fields are authenticated as additional data. All choices are fixed by format version; attacker-controlled KDF parameters are rejected before derivation.
- The fixed 48-byte big-endian header contains the eight ASCII bytes `JZENC001`, a 32-bit version (`1`), a 32-bit iteration count (`600000`), the salt, the nonce, and a 32-bit suite identifier (`1`, AES-256-GCM/PBKDF2-HMAC-SHA256). Ciphertext and the final 16-byte GCM tag follow it. Unknown versions/suites or lengths are rejected; there is no optional unauthenticated metadata.
- Encrypted input and decrypted inner ZIP are bounded to the existing 20 GiB snapshot limit (plus the fixed header/tag overhead for encrypted bytes). Buffers stay bounded. Bouncy Castle streams unauthenticated plaintext only into a private temporary file; that file is never parsed, restored, or published until tag validation and stream close succeed. The existing snapshot reader then verifies checksum, structure, relationship semantics and target emptiness before transactional writes.
- During backup, local disk needs room for the plaintext snapshot, encrypted output and a decrypted verification copy at once (approximately three times the snapshot ZIP size). During restore, the source encrypted file is retained while two plaintext copies may coexist, because the existing restore reader also makes its own private immutable copy. Use an encrypted local filesystem where your threat model requires protection from administrators, disk inspection or swap. Encryption protects stored snapshot contents, not a compromised running server or a weak passphrase.

## Implementation references

The exact Maven dependency is `org.bouncycastle:bcprov-jdk18on:1.86`, a release listed by the [official Bouncy Castle download page](https://www.bouncycastle.org/download/bouncy-castle-java/). The code uses the established [GCMBlockCipher API](https://downloads.bouncycastle.org/java/docs/bcprov-jdk18on-javadoc/org/bouncycastle/crypto/modes/GCMBlockCipher.html), including final authentication failure handling, and the JCA `PBKDF2WithHmacSHA256` key derivation API. It does not register a global security provider or define a custom block cipher/chunk cipher.

## Owner generation records

`GET /api/backups/status` returns explicit system configuration/verification state and the owner-content export boundary. `GET /api/backups/history?page=0` returns newest-first pages of at most 20 records scoped to the authenticated principal. Each record has only an opaque ID, `OWNER_CONTENT_EXPORT`, `GENERATED`, generation time and ZIP byte count. Owner history reads and new generations prune records older than 90 days and keep at most 1,000 records per owner. No background deletion schedule is installed. The usual CSRF and expected-account guards continue to apply to `POST /api/export`. No saved-server-file download URL is returned.

## Repeatable synthetic terminal acceptance

After packaging the application, the reusable POSIX PTY check exercises the real interactive console commands against disposable H2 databases:

```sh
python3 scripts/encrypted-cli-smoke.py \
  --jar target/personal-journal-2.0.0.jar \
  --java "$JAVA_HOME/bin/java" \
  --report /tmp/encrypted-cli-smoke-report.json
```

It generates random synthetic secrets only in process memory, refuses unexpected secret echo, confirms verification against an occupied source, checks dry-run/apply/occupied-target refusal, wrong-key rejection and no-overwrite behavior, and removes its private database/file fixture. The report contains only check results and the tested JAR hash. It does not connect to MySQL, deploy anything, or establish verification of a real installation.
