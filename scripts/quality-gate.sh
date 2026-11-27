#!/usr/bin/env bash
# Runs every check bound to the Maven build and returns Maven's exit code unchanged.
# Requires JAVA_HOME pointing at a JDK 21+ (the Enforcer rule rejects older JDKs).
set -euo pipefail
cd "$(dirname "$0")/.."
./mvnw -B -ntp clean verify
