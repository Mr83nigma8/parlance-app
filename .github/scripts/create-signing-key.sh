#!/usr/bin/env bash
# Makes a private signing key, locked with the password in SIGNING_PASSWORD. Usage: create-signing-key.sh <out.p12>
set -euo pipefail
if [ "${#SIGNING_PASSWORD}" -lt 24 ] || ! grep -qE '^[!-~]+$' <<<"$SIGNING_PASSWORD"; then
  echo "::error::SIGNING_PASSWORD must be at least 24 letters, digits or symbols, with no spaces."; exit 1
fi
# The locked file sits in the repository, so guessing the password is made slow.
slow=(-J-Dkeystore.pkcs12.keyPbeIterationCount=1000000 -J-Dkeystore.pkcs12.certPbeIterationCount=1000000 -J-Dkeystore.pkcs12.macIterationCount=1000000)
keytool "${slow[@]}" -genkeypair -keystore "$1" -storetype PKCS12 -alias parlance -keyalg RSA -keysize 4096 \
  -validity 20000 -dname "CN=Parlance, O=Parlance" -storepass:env SIGNING_PASSWORD
