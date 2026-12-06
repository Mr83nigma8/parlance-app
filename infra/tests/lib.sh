# shellcheck shell=bash
# Small assertion helpers for the infra tests. Sourced, not run.

failures=0

pass() { printf 'ok    %s\n' "$*"; }
fail() {
  printf 'FAIL  %s\n' "$*"
  failures=$((failures + 1))
}

# check DESCRIPTION COMMAND...: passes when the command succeeds.
check() {
  local description="$1"
  shift
  if "$@"; then pass "${description}"; else fail "${description}"; fi
}

contains() { grep -qF -- "$2" "$1"; }      # FILE TEXT
lacks() { ! grep -qF -- "$2" "$1"; }       # FILE TEXT
lacks_match() { ! grep -qE -- "$2" "$1"; } # FILE EXTENDED_REGEX
same_lines() { diff -u "$1" "$2"; }        # EXPECTED_FILE ACTUAL_FILE
equals() { [[ "$1" == "$2" ]]; }           # EXPECTED ACTUAL
differs() { [[ "$1" != "$2" ]]; }          # UNEXPECTED ACTUAL

# Prints a scenario's output when one of its checks failed.
show_output_if_failed() {   # FAILURES_BEFORE OUTPUT_FILE
  if (( failures > $1 )); then
    echo "----- output -----"
    cat "$2"
    echo "------------------"
  fi
}

finish() {
  if (( failures > 0 )); then
    echo "${failures} check(s) failed."
    exit 1
  fi
  echo "All checks passed."
}
