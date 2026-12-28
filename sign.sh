#!/bin/sh
# Signs a GitHub release build (:app:assembleGithubRelease). Usage: sh sign.sh unsigned.apk SkipWise.apk
# Needs ANDROID_HOME, and the signing folder, which is never committed.
# Versions up to 1.8 used Android's debug key. The lineage proves the new key is ours, so updates still install.
# Android 13 and newer see the new key. Older versions handle key changes unreliably, so they keep seeing the old one.
set -e
keys="${SKIPWISE_KEYS:-$HOME/skipwise-signing}"
command -v cygpath >/dev/null && keys="$(cygpath -m "$keys")"
java -jar "$ANDROID_HOME/build-tools/35.0.0/lib/apksigner.jar" sign --out "$2" --v4-signing-enabled false \
    --lineage "$keys/lineage.bin" \
    --ks "$keys/old-debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --next-signer --ks "$keys/skipwise.jks" --ks-key-alias skipwise --ks-pass "file:$keys/password.txt" "$1"
