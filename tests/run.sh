#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/org/cardioledger/Logic.java tests/LogicTest.java
java -cp "$TMP" org.cardioledger.LogicTest
