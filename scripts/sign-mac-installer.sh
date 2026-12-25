#!/usr/bin/env bash
# Signs the Mac installer of the desktop app, and has Apple check it (notarization), so that macOS opens it without a warning.
#
#   scripts/sign-mac-installer.sh <unsigned.dmg> <signed.dmg> <identity>
#
# <identity>: the SHA-1 or name of a "Developer ID Application" certificate in the keychain. "-" signs without a certificate and
# without Apple, only to try the script: such an installer still gets the warning.
# Needs NOTARY_KEY (path of the .p8 file), NOTARY_KEY_ID and NOTARY_ISSUER, from an App Store Connect API key.
# It builds nothing and never starts the app: no code of a dependency runs while the certificate is within reach.
set -euo pipefail

[ $# = 3 ] || { echo "Usage: $0 <unsigned.dmg> <signed.dmg> <identity>"; exit 2; }
unsigned=$1 signed=$2 identity=$3
[ -f "$unsigned" ] || { echo "No such file: $unsigned"; exit 2; }
[ ! -e "$signed" ] || { echo "Already there: $signed"; exit 2; }
entitlements=$(cd "$(dirname "$0")/.." && pwd)/apps/mobile/desktopApp/Folio.entitlements
timestamp=--timestamp
if [ "$identity" = - ]; then timestamp=--timestamp=none; else : "${NOTARY_KEY:?}" "${NOTARY_KEY_ID:?}" "${NOTARY_ISSUER:?}"; fi

work=$(mktemp -d)
mount=$work/mount
eject() { if [ -d "$mount/Folio.app" ]; then for _ in 1 2 3 4 5; do hdiutil detach -quiet "$mount" && return; sleep 2; done; hdiutil detach -force "$mount"; fi; }
trap 'eject || true; rm -rf "$work"' EXIT

sign() { codesign --force --options runtime "$timestamp" --sign "$identity" "$@"; }
is_code() { file -b "$1" | grep -q '^Mach-O'; }

# Sends a .zip or .dmg to Apple and waits. Apple's reasons are shown when it refuses.
notarize() {
  local key=(--key "$NOTARY_KEY" --key-id "$NOTARY_KEY_ID" --issuer "$NOTARY_ISSUER") answer id status
  answer=$(xcrun notarytool submit "$1" "${key[@]}" --wait --timeout 30m --output-format json) || true
  id=$(plutil -extract id raw -o - - <<< "$answer" 2>/dev/null || true)
  status=$(plutil -extract status raw -o - - <<< "$answer" 2>/dev/null || true)
  echo "Apple on $(basename "$1"): ${status:-no answer}"
  [ "$status" = Accepted ] && return
  echo "$answer"
  if [ -n "$id" ]; then xcrun notarytool log "$id" "${key[@]}" || true; fi
  return 1
}

echo "== Open the installer for changes"
hdiutil convert -quiet "$unsigned" -format UDRW -o "$work/open.dmg"
# Signatures take room.
hdiutil resize -size "$(($(stat -f %z "$work/open.dmg") / 1048576 + 60))m" "$work/open.dmg"
mkdir "$mount"
hdiutil attach -quiet -nobrowse -noautoopen -mountpoint "$mount" "$work/open.dmg"
app=$mount/Folio.app
[ -d "$app" ] || { echo "There is no Folio.app in $unsigned"; exit 1; }

echo "== Sign the code inside the libraries (.jar), which Apple looks into"
while IFS= read -r -d '' jar; do
  inside=$(unzip -Z1 "$jar" | grep -E '\.(dylib|jnilib)$' || true)
  [ -n "$inside" ] || continue
  rm -rf "$work/jar"; mkdir "$work/jar"
  while IFS= read -r name; do
    # The names come from libraries of others: one that starts with - would be an option of zip, which can start programs.
    [[ "/$name/" =~ ^(/[A-Za-z0-9_][A-Za-z0-9_.+-]*)+/$ ]] || { echo "Refused, an unusual name in $(basename "$jar"): $name"; exit 1; }
    unzip -q "$jar" "$name" -d "$work/jar"
    sign "$work/jar/$name"
    (cd "$work/jar" && zip -q -X "$jar" -- "$name")
    echo "$(basename "$jar"): $name"
  done <<< "$inside"
  unzip -tq "$jar" > /dev/null
done < <(find "$app" -type f -name '*.jar' -print0)

echo "== Sign every program and library, then what holds them, from the inside out"
main=$app/Contents/MacOS/Folio
while IFS= read -r -d '' code; do
  if [ "$code" = "$main" ] || ! is_code "$code"; then continue; fi
  case $(file -b "$code") in *executable*) sign --entitlements "$entitlements" "$code" ;; *) sign "$code" ;; esac
done < <(find "$app" -type f ! -name '*.jar' -print0)
sign "$app/Contents/runtime"
sign --entitlements "$entitlements" "$app"
codesign --verify --deep --strict "$app"

if [ "$identity" != - ]; then
  echo "== Apple checks the app; its answer goes into the app, so that it also opens without internet"
  ditto -c -k --keepParent "$app" "$work/Folio.zip"
  notarize "$work/Folio.zip"
  xcrun stapler staple "$app"
fi

echo "== Close the installer"
rm -rf "$mount/.fseventsd"
eject
hdiutil convert -quiet "$work/open.dmg" -format UDZO -imagekey zlib-level=9 -o "$work/signed.dmg"
codesign --force "$timestamp" --sign "$identity" "$work/signed.dmg"
if [ "$identity" != - ]; then
  notarize "$work/signed.dmg"
  xcrun stapler staple "$work/signed.dmg"
fi

echo "== Look at the result as another Mac would"
hdiutil verify -quiet "$work/signed.dmg"
hdiutil attach -quiet -readonly -nobrowse -noautoopen -mountpoint "$mount" "$work/signed.dmg"
codesign --verify --deep --strict "$app"
if [ "$identity" != - ]; then
  xcrun stapler validate "$app"
  xcrun stapler validate "$work/signed.dmg"
  spctl --assess --verbose=2 --type execute "$app"
  spctl --assess --verbose=2 --type open --context context:primary-signature "$work/signed.dmg"
fi
eject
mv "$work/signed.dmg" "$signed"
echo "Ready: $signed"
