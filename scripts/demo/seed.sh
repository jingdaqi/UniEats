#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$1/seed"
mkdir "$classes"
# Use the same H2 driver as the running services, including with a custom Maven cache.
archive="$PWD/order-service/target/order-service-1.0.0.jar"
driver=$(jar tf "$archive" | grep -E '^BOOT-INF/lib/h2-[0-9].*\.jar$')
(cd "$classes" && jar xf "$archive" "$driver")
javac -encoding UTF-8 -cp "$classes/$driver" -d "$classes" scripts/demo/*.java
java -cp "$classes:$classes/$driver" Seed "$1/db"
