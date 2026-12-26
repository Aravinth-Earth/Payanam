#  SPDX-FileCopyrightText: 2026 Aravinth-Earth
#  SPDX-License-Identifier: AGPL-3.0-or-later
# ProGuard rules for the Compose Desktop release distribution (:desktop).

# SQLite JDBC probes org.slf4j.Logger reflectively and falls back to JDK logging.
# No SLF4J binding is shipped; do not add one. Suppresses only those missing-class warnings.
-dontwarn org.slf4j.**
# Keep the release log free of the optional-lookup note.
-dontnote org.slf4j.**
# Required: ProGuard 7.7.0's optimizer emitted an invalid StackMapTable for a Compose lambda
# (VerifyError on the Windows release build). Shrinking and obfuscation stay enabled.
-dontoptimize
