#!/bin/sh
set -eu

if [ "$#" -ne 2 ]; then
  printf '%s\n' 'Usage: sh backend/benchmarks/run-gemini-website.sh CONFIRMED_RPD CONFIRMED_REMAINING' >&2
  exit 2
fi
if [ "${SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED:-}" != true ] || [ -z "${GEMINI_API_KEY:-}" ]; then
  printf '%s\n' 'Use the billing-disabled Gemini project and run from the terminal with GEMINI_API_KEY already exported.' >&2
  exit 2
fi

root=$(cd "$(dirname "$0")/../.." && pwd)
build=$(mktemp -d "${TMPDIR:-/tmp}/solaraith-gemini-compile.XXXXXX")
trap 'rm -rf -- "$build"' EXIT
cp -R "$root/backend/pom.xml" "$root/backend/src" "$build/"
mockito="$HOME/.m2/repository/org/mockito/mockito-core/5.14.2/mockito-core-5.14.2.jar"
env -u GEMINI_API_KEY mvn -o -Daether.syncContext.named.factory=noop "-DargLine=-javaagent:$mockito" \
  -f "$build/pom.xml" -Dtest=AiServiceTest test
classpath=$(python3 - "$build/target/surefire-reports" <<'PY'
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

report = next(Path(sys.argv[1]).glob("TEST-*AiServiceTest.xml"))
print(ET.parse(report).find(".//property[@name='java.class.path']").get("value"))
PY
)
output=$(mktemp -d "${TMPDIR:-/tmp}/solaraith-gemini-preview.XXXXXX")
java "-javaagent:$mockito" -cp "$classpath" com.solaraith.backend.service.GeminiWebsiteBenchmark "$1" "$2" "$root" "$output"
