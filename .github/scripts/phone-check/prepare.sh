#!/usr/bin/env bash
# Prepares CI's throwaway copy of the source for the check on a real Android system. Nothing here is
# committed or shipped: this copy of the owner's kind of build (release, not debug) asks the stand-ins for
# Gemini and ChatGPT on this computer instead of Google and OpenAI, trusts the certificate made here for it, and runs on the
# emulator's processor.
set -euo pipefail
work="$1"
mkdir -p "$work"
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -keyout "$work/key.pem" -out "$work/ca.pem" \
  -subj "/CN=Parlance phone check" -addext "subjectAltName=IP:10.0.2.2" 2>/dev/null

copy=android/app/src/release
mkdir -p "$copy/res/raw" "$copy/res/xml"
cp "$work/ca.pem" "$copy/res/raw/phone_check_ca.pem"
cat > "$copy/res/xml/phone_check_network.xml" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <domain-config>
        <domain includeSubdomains="false">10.0.2.2</domain>
        <trust-anchors>
            <certificates src="@raw/phone_check_ca" />
        </trust-anchors>
    </domain-config>
</network-security-config>
XML
cat > "$copy/AndroidManifest.xml" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <!-- Android 17 asks before an app may reach the local network, where the stand-in is. -->
    <uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
    <application android:networkSecurityConfig="@xml/phone_check_network" />
</manifest>
XML

module=android/app/src/main/kotlin/app/parlance/di/GeminiModule.kt
sed -i 's|geminiService(keys, cap)$|geminiService(keys, cap, app.parlance.core.gateway.GeminiConfig(baseUrl = "https://10.0.2.2:8443/"))|' "$module"
grep -q "10.0.2.2:8443" "$module"
module=android/app/src/main/kotlin/app/parlance/di/ChatGptModule.kt
sed -i 's|= ChatGptConfig.DEFAULT$|= ChatGptConfig("https://10.0.2.2:8443", "https://10.0.2.2:8443/v1")|' "$module"
grep -q "10.0.2.2:8443" "$module"
sed -i 's|abiFilters += "arm64-v8a"|abiFilters += "x86_64"|' android/app/build.gradle.kts
grep -q 'abiFilters += "x86_64"' android/app/build.gradle.kts
