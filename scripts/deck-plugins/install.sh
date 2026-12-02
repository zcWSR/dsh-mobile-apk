#!/usr/bin/env bash
# Run as the DroidDeck guest user; inputs are prepare.py's archive and mount.cjs.
set -euo pipefail
umask 077
archive=$(realpath "${1:?path to deck-web-plugins.tar.gz}")
mount_script=$(realpath "${2:?path to mount.cjs}")
engine="$(npm root -g)/@deepseek-ai/dsh"
node -e 'if (require(process.argv[1]).version !== "0.2.2-rc.5") throw Error("DSH rc.5 required")' "$engine/package.json"
profile="${DSH_HOME:-$HOME/.dsh}/profiles/web"
test -f "$profile/package.json" && test -f "$profile/cordis.patch.yml"
base="$HOME/.local/share/dsh-deck/plugins"
mkdir -p "$base"
exec 9>"$base/install.lock"
flock -x 9
# Hash uncompressed files as a new archive may have a different gzip timestamp.
digest=$(gzip -dc "$archive" | sha256sum | cut -d' ' -f1)
release="$base/$digest"
if [[ ! -d "$release" ]]; then
  staging=$(mktemp -d "$base/.stage.XXXXXXXX")
  trap 'rm -rf -- "$staging"' EXIT
  mkdir "$staging/packages" "$staging/node_modules"
  tar -xzf "$archive" --no-same-owner -C "$staging/packages"
  ln -s "$(realpath "$engine/node_modules/@deepseek-ai")" "$staging/node_modules/@deepseek-ai"
  for package in dsh-host-web-compat dsh-client-ui-responsive; do
    test -f "$staging/packages/$package/lib/index.js"
  done
  mv "$staging" "$release"
  trap - EXIT
fi
backup=$(mktemp -d "$base/profile-before.XXXXXXXX")
cp -p "$profile/package.json" "$profile/cordis.patch.yml" "$backup/"
node "$mount_script" "$profile" "$release/packages"
printf 'Profile updated: %s\nBackup: %s\n' "$profile" "$backup"
