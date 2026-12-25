#!/usr/bin/env bash
# Signs Parlance.apk with the private key, passing the old test key on to it (docs/DECISIONS.md, 2026-12-24).
# Android then updates the installed app as usual, and afterward refuses anything signed with the test key alone.
# Usage: SIGNING_PASSWORD=... sign-release.sh <private.p12> <test-signing.p12> <in.apk> <out.apk>
set -euo pipefail
new="$1" old="$2" in="$3" out="$4"
tools="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
export OLD_PASSWORD=parlance-test
old_key=(--ks "$old" --ks-type pkcs12 --ks-key-alias parlance-test --ks-pass env:OLD_PASSWORD)
new_key=(--ks "$new" --ks-type pkcs12 --ks-key-alias parlance --ks-pass env:SIGNING_PASSWORD)
"${tools}apksigner" rotate --out "$work/lineage" --old-signer "${old_key[@]}" --new-signer "${new_key[@]}"
"${tools}apksigner" sign "${old_key[@]}" --next-signer "${new_key[@]}" \
  --lineage "$work/lineage" --rotation-min-sdk-version 28 --out "$out" "$in"

want="$(keytool -exportcert -keystore "$new" -storetype PKCS12 -alias parlance -storepass:env SIGNING_PASSWORD 2>/dev/null | sha256sum | cut -d' ' -f1)"
[ "${#want}" -eq 64 ]
# The owner's phone runs a much newer Android than 28, so only the private key may count there.
certs="$("${tools}apksigner" verify --min-sdk-version 29 --print-certs "$out")"
echo "$certs" | grep -E "certificate (DN|SHA-256 digest):"
found="$(grep -oE "certificate SHA-256 digest: [0-9a-f]+" <<<"$certs" | sed 's/.*: //' | sort -u)"
[ "$found" = "$want" ] || { echo "::error::The APK isn't signed with the private key."; exit 1; }
passes="$("${tools}apksigner" lineage --in "$out" --print-certs -v)"
echo "$passes"
grep -q 7931477e4a090e809fefa378888d0e953d52787d79588da41c0e1cd8dd61a133 <<<"$passes" \
  || { echo "::error::The APK doesn't follow on from the test key, so it couldn't update the installed app."; exit 1; }
if grep -qi "rollback capability *: *true" <<<"$passes"; then
  echo "::error::The test key could take the app back."; exit 1
fi
