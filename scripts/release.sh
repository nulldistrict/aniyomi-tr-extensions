#!/usr/bin/env bash
# Builds signed release APKs and publishes them to the extension repo branch.
#
#   scripts/release.sh [anime|manga]     (default: anime)
#
#   anime: src/tr/*       built in yuzono/anime-extensions  -> branch `repo`
#   manga: manga/src/tr/* built in keiyoushi/extensions-source -> branch `repo-manga`
#
# Env (defaults in brackets):
#   BUILD_DIR    build tree checkout                [../anime-extensions | ../manga-extensions]
#   SIGNING_DIR  dir with signingkey.jks + env file [~/.config/aniyomi-signing]
#   PUSH=0       build and commit, but don't push
set -euo pipefail

KIND=${1:-anime}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
case "$KIND" in
  anime)
    SRC_DIR=$ROOT/src/tr
    BUILD_DIR=${BUILD_DIR:-$ROOT/anime-extensions}
    BRANCH=repo
    PUBLISH=(publish-repo.py '[]' true)
    ;;
  manga)
    SRC_DIR=$ROOT/manga/src/tr
    BUILD_DIR=${BUILD_DIR:-$ROOT/manga-extensions}
    BRANCH=repo-manga
    PUBLISH=(publish-manga-repo.py)
    ;;
  *) echo "usage: $0 [anime|manga]" >&2; exit 2 ;;
esac
SIGNING_DIR=${SIGNING_DIR:-$HOME/.config/aniyomi-signing}
mapfile -t EXTS < <(find "$SRC_DIR" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' | sort)

[ -f "$SIGNING_DIR/signingkey.jks" ] || { echo "missing $SIGNING_DIR/signingkey.jks" >&2; exit 1; }
set -a; . "$SIGNING_DIR/env"; set +a
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}

# 1. Sync sources into the build tree and build
tasks=()
for e in "${EXTS[@]}"; do
  mkdir -p "$BUILD_DIR/src/tr/$e"
  rsync -a --delete --exclude=build "$SRC_DIR/$e/" "$BUILD_DIR/src/tr/$e/"
  tasks+=(":src:tr:$e:assembleRelease")
done
ln -sf "$SIGNING_DIR/signingkey.jks" "$BUILD_DIR/signingkey.jks"
(cd "$BUILD_DIR" && ./gradlew "${tasks[@]}")

# 2. Collect artifacts
WORK=$(mktemp -d); trap 'rm -rf "$WORK"; git -C "$ROOT" worktree remove --force "$WORK/repo" 2>/dev/null || true' EXIT
for e in "${EXTS[@]}"; do
  mkdir -p "$WORK/artifacts/$e/outputs/apk/release"
  cp "$BUILD_DIR/src/tr/$e/build/keiyoushi-source-info.json" "$WORK/artifacts/$e/"
  cp "$BUILD_DIR/src/tr/$e/build/outputs/apk/release/"*.apk "$WORK/artifacts/$e/outputs/apk/release/"
done

# 3. Python env for the index script
VENV="$SIGNING_DIR/venv"
[ -x "$VENV/bin/python" ] || { python3 -m venv "$VENV"; "$VENV/bin/pip" -q install protobuf; }

# 4. Check out the repo branch (create orphan on first run) and regenerate the index
cd "$ROOT"
git fetch -q origin "$BRANCH" 2>/dev/null || true
if git rev-parse -q --verify "origin/$BRANCH" >/dev/null; then
  git worktree add -q -B "$BRANCH" "$WORK/repo" "origin/$BRANCH"
else
  git worktree add -q --detach "$WORK/repo"
  git -C "$WORK/repo" checkout -q --orphan "$BRANCH"
  git -C "$WORK/repo" rm -rfq .
  echo '{}' > "$WORK/repo/index.json"
fi
(cd "$WORK/repo" && ARTIFACTS_DIR="$WORK/artifacts" "$VENV/bin/python" "$ROOT/scripts/${PUBLISH[0]}" "${PUBLISH[@]:1}")

cd "$WORK/repo"
git add -A
if git diff --cached --quiet; then echo "$BRANCH branch already up to date"; exit 0; fi
git commit -q -m "Update extensions repo"
[ "${PUSH:-1}" = 0 ] || git push -u origin "$BRANCH"
