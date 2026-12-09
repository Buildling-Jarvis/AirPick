#!/usr/bin/env bash
# Downloads the offline Vosk speech models into app/src/main/assets/models/ (not stored in git: too large).
set -euo pipefail
cd "$(dirname "$0")/.."
DEST=app/src/main/assets/models
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT

fetch() { # <lang-code> <vosk-model-name>
  local code=$1 name=$2
  if [ -f "$DEST/$code/am/final.mdl" ]; then echo "✓ $code already present"; return; fi
  echo "↓ $name"
  curl -fL --progress-bar -o "$TMP/$name.zip" "https://alphacephei.com/vosk/models/$name.zip"
  unzip -q "$TMP/$name.zip" -d "$TMP"
  rm -rf "${DEST:?}/$code"; mkdir -p "$DEST"
  mv "$TMP/$name" "$DEST/$code"
  rm -f "$DEST/$code/README"
  # Word list used by the app to warn about phrases the model can't recognise
  python3 -I tools/fstsyms.py "$DEST/$code/graph/Gr.fst" > "$DEST/$code/graph/words.txt"
  echo "✓ $code ($(wc -l < "$DEST/$code/graph/words.txt") words)"
}

fetch en vosk-model-small-en-us-0.15
fetch te vosk-model-small-te-0.42
