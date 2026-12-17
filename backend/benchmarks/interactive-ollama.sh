#!/usr/bin/env bash
# One explicitly opted-in trial. No server, datasource, remote client or model installation.
set -euo pipefail
umask 077
[[ ${SOLARAITH_ALLOW_LOCAL_TRIAL:-} == YES ]] || { echo 'Local trial not enabled.' >&2; exit 2; }
[[ $# == 3 ]] || { echo 'Expected model, full|guided, scenario.' >&2; exit 2; }
case "$1" in llama3.2|qwen2.5-coder:3b|qwen2.5-coder:1.5b) ;; *) exit 2;; esac
case "$2" in full|guided) ;; *) exit 2;; esac
case "$3" in tasks|inventory|contacts|expenses|library) ;; *) exit 2;; esac
cd "$(dirname "$0")/.."
dir=$(mktemp -d /private/tmp/solaraith-trial.XXXXXXXX)
echo "Trial directory $dir"
sample() {
  date -u '+%FT%TZ'
  memory_pressure -Q
  sysctl vm.swapusage
}
sample >> "$dir/memory.log"
(while sleep 3; do sample >> "$dir/memory.log"; done) &
monitor=$!
trap 'kill "$monitor" 2>/dev/null || true' EXIT
env -i JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to a compatible JDK}" PATH="$PATH" HOME="$HOME" TMPDIR="$dir" SOLARAITH_ALLOW_LOCAL_TRIAL=YES \
  mvn -o -Dtest=InteractiveOllamaBenchmark "-Dtrial.model=$1" "-Dtrial.mode=$2" "-Dtrial.scenario=$3" \
  "-Dtrial.output=$dir" test > "$dir/maven.log" 2>&1
sample >> "$dir/memory.log"
cat "$dir/result.json"
