#!/usr/bin/env bash
set -euo pipefail

print_banner() {
    local cyan='' reset='' animate=0
    if [ -t 1 ] && [ "${TERM:-dumb}" != "dumb" ]; then
        cyan=$'\033[1;36m'
        reset=$'\033[0m'
        if sleep 0.001 2>/dev/null; then animate=1; fi
    fi
    printf '%s' "$cyan"
    while IFS= read -r line; do
        printf '%s\n' "$line"
        if [ "$animate" -eq 1 ]; then sleep 0.03; fi
    done <<'BANNER'
  __ _                                                
 / _\ |__   __ _ _ __ ___  _ __   ___   ___  _ __ ___ 
 \ \| '_ \ / _` | '_ ` _ \| '_ \ / _ \ / _ \| '__/ _ \
 _\ \ | | | (_| | | | | | | |_) | (_) | (_) | | |  __/
 \__/_| |_|\__,_|_| |_| |_| .__/ \___/ \___/|_|  \___|
                          |_|                 android
BANNER
    printf '%s' "$reset"
    echo
}

usage() {
    cat <<EOF
Usage:
  $0 [VERSION] [build options]
  $0 --list
  $0 --delete TAG [-d TAG ...]
  $0 --delete-all [--yes]
  $0 -h | --help

Build:
  VERSION           Exact version to build (e.g. 1.2, 1.2.0,
                    1.2.0-beta.1, v1.2). Short versions are normalized
                    to full SemVer (1.2 -> 1.2.0).
                    If omitted, derived from the current git state.
  -b, --beta        Force a beta (prerelease) build
  -s, --stable      Force a stable release build
  --update-core     Run 'git submodule update --remote core' before building
  --no-publish      Build APKs only; do not bump gradle, tag, or publish
  -m, --notes TEXT  Custom release notes (optional)

Release management (requires gh CLI):
  -l, --list        List releases, newest first
  -d, --delete TAG  Delete release with this tag AND the remote/local git tag
                    (repeat: -d v1.2.0-beta.1 -d v1.2.0-beta.2)
  --delete-all      Delete ALL releases and their tags
  -y, --yes         Skip confirmation prompt (only for --delete-all)
  -h, --help        Show this help
EOF
}

die() { echo "error: $*" >&2; exit 1; }
log() { echo "==> $*"; }

setup_java() {
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        return
    fi
    local candidates=(
        "/opt/android-studio/jbr"
        "/usr/share/android-studio/jbr"
        "$HOME/.local/share/JetBrains/Toolbox/apps/android-studio/jbr"
        "/usr/lib/jvm/java-21-openjdk"
        "/usr/lib/jvm/java-17-openjdk"
    )
    for dir in "${candidates[@]}"; do
        if [ -x "$dir/bin/java" ]; then
            export JAVA_HOME="$dir"
            export PATH="$JAVA_HOME/bin:$PATH"
            log "using Java from $JAVA_HOME"
            return
        fi
    done
}

normalize_core() {
    local raw="${1#[vV]}" core part
    core="${raw%%-*}"
    core="${core%%+*}"
    [[ "$core" =~ ^[0-9]+(\.[0-9]+){0,2}$ ]] || return 1
    local -a parts=()
    IFS='.' read -r -a parts <<< "$core"
    if [ "${#parts[@]}" -lt 1 ] || [ "${#parts[@]}" -gt 3 ]; then
        return 1
    fi
    local -a out=()
    for part in "${parts[@]}"; do
        [[ "$part" =~ ^[0-9]+$ ]] || return 1
        out+=("$((10#$part))")
    done
    while [ "${#out[@]}" -lt 3 ]; do out+=(0); done
    printf '%s.%s.%s' "${out[0]}" "${out[1]}" "${out[2]}"
}

normalize_version() {
    local core pre="" rest="$1"
    rest="${rest#[vV]}"
    rest="${rest//[[:space:]]/}"
    [ -n "$rest" ] || return 1
    if [[ "$rest" == *-* ]]; then
        pre="${rest#*-}"
        rest="${rest%%-*}"
        [ -n "$pre" ] || return 1
    fi
    rest="${rest%%+*}"
    core="$(normalize_core "$rest")" || return 1
    if [ -n "$pre" ]; then
        printf '%s-%s' "$core" "$pre"
    else
        printf '%s' "$core"
    fi
}

latest_base_version() {
    local tag
    tag="$(git describe --tags --exact-match 2>/dev/null || git describe --tags --abbrev=0 2>/dev/null || true)"
    if [ -z "$tag" ]; then
        grep -E 'versionName\s*=' app/build.gradle.kts | head -n1 | sed -E 's/.*"([^"]+)".*/\1/' | xargs -I{} bash -c 'normalize_core "$1" 2>/dev/null || echo "1.1.0"' _ {}
        return
    fi
    normalize_core "$tag" 2>/dev/null || echo "1.1.0"
}

next_beta_number() {
    local base="$1" max=0 n t
    count_tags() {
        local tag
        while IFS= read -r tag; do
            tag="${tag##*refs/tags/}"
            tag="${tag%%^*}"
            case "$tag" in
                "v${base}-beta."*)
                    n="${tag#v${base}-beta.}"
                    if [[ "$n" =~ ^[0-9]+$ ]]; then
                        n=$((10#$n))
                        if (( n > max )); then max=$n; fi
                    fi
                    ;;
            esac
        done <<< "$1"
    }
    if command -v gh >/dev/null 2>&1; then
        if t="$(gh release list --limit 1000 --json tagName -q '.[].tagName' 2>/dev/null)" && [ -n "$t" ]; then
            count_tags "$t"
        fi
    fi
    if t="$(git tag -l "v${base}-beta.*" 2>/dev/null)" && [ -n "$t" ]; then
        count_tags "$t"
    fi
    if t="$(git ls-remote --tags origin "refs/tags/v${base}-beta.*" 2>/dev/null)" && [ -n "$t" ]; then
        count_tags "$t"
    fi
    echo $((max + 1))
}

delete_one_tag() {
    local tag="$1"
    log "deleting release and tag $tag"
    gh release delete "$tag" --yes 2>/dev/null || true
    git push origin ":refs/tags/$tag" 2>/dev/null || true
    git tag -d "$tag" 2>/dev/null || true
}

MODE=""
VERSION_ARG=""
DO_LIST=0
DO_DELETE_ALL=0
ASSUME_YES=0
SHOW_HELP=0
NO_PUBLISH=0
UPDATE_CORE=0
RELEASE_NOTES=""
DELETE_TAGS=()

while [ $# -gt 0 ]; do
    case "$1" in
        -b|--beta)      MODE="beta";     shift ;;
        -s|--stable)    MODE="stable";   shift ;;
        -l|--list)      DO_LIST=1;       shift ;;
        --delete-all)   DO_DELETE_ALL=1; shift ;;
        -y|--yes)       ASSUME_YES=1;    shift ;;
        --no-publish)   NO_PUBLISH=1;    shift ;;
        --update-core)  UPDATE_CORE=1;   shift ;;
        -h|--help)      SHOW_HELP=1;     shift ;;
        -m|--notes)
            shift
            [ $# -gt 0 ] || die "--notes requires text"
            RELEASE_NOTES="$1"; shift ;;
        -d|--delete)
            shift
            [ $# -gt 0 ] || die "--delete requires a tag argument"
            [ "${1#-}" = "$1" ] || die "--delete requires a tag, got option: $1"
            DELETE_TAGS+=("$1"); shift ;;
        --) shift; break ;;
        -*) die "unknown option: $1 (try --help)" ;;
        *)
            [ -z "$VERSION_ARG" ] || die "unexpected argument: $1"
            VERSION_ARG="$1"; shift ;;
    esac
done

[ $# -eq 0 ] || die "unexpected trailing arguments: $*"

if [ "$SHOW_HELP" -eq 1 ]; then
    usage; exit 0
fi

cd "$(dirname "$0")"

active_ops=0
[ "$DO_LIST" -eq 1 ]         && active_ops=$((active_ops + 1))
[ "$DO_DELETE_ALL" -eq 1 ]   && active_ops=$((active_ops + 1))
[ ${#DELETE_TAGS[@]} -gt 0 ] && active_ops=$((active_ops + 1))
if [ "$active_ops" -gt 1 ]; then
    die "conflicting operations: pick one of --list / --delete / --delete-all"
fi

if [ "$DO_LIST" -eq 1 ]; then
    command -v gh >/dev/null || die "gh CLI is required for --list"
    log "listing releases"
    gh release list --limit 1000
    exit 0
fi

if [ ${#DELETE_TAGS[@]} -gt 0 ]; then
    command -v gh >/dev/null || die "gh CLI is required for --delete"
    for t in "${DELETE_TAGS[@]}"; do
        delete_one_tag "$t"
    done
    exit 0
fi

if [ "$DO_DELETE_ALL" -eq 1 ]; then
    command -v gh >/dev/null || die "gh CLI is required for --delete-all"
    if [ "$ASSUME_YES" -ne 1 ]; then
        read -r -p "Delete ALL GitHub releases and remote tags? [y/N] " ans
        [[ "$ans" =~ ^[yY]$ ]] || exit 0
    fi
    tags="$(gh release list --limit 1000 --json tagName -q '.[].tagName')"
    for t in $tags; do
        delete_one_tag "$t"
    done
    exit 0
fi

print_banner
setup_java

touch .gitignore
grep -qxF 'dist/' .gitignore || echo 'dist/' >> .gitignore

IS_PRERELEASE=0
if [ -n "$VERSION_ARG" ]; then
    NORM="$(normalize_version "$VERSION_ARG")" || die "invalid version: $VERSION_ARG"
    BASE="${NORM%%-*}"
    if [ "$MODE" = "beta" ]; then
        if [[ "$NORM" == *-* ]]; then
            VERSION="$NORM"
        else
            N="$(next_beta_number "$BASE")"
            VERSION="${BASE}-beta.${N}"
        fi
        IS_PRERELEASE=1
    elif [ "$MODE" = "stable" ]; then
        VERSION="$BASE"
    else
        VERSION="$NORM"
        [[ "$VERSION" == *-* ]] && IS_PRERELEASE=1
    fi
else
    BASE="$(latest_base_version)"
    if [ "$MODE" = "beta" ]; then
        N="$(next_beta_number "$BASE")"
        VERSION="${BASE}-beta.${N}"
        IS_PRERELEASE=1
    elif [ "$MODE" = "stable" ]; then
        VERSION="$BASE"
    else
        SHA="$(git rev-parse --short HEAD)"
        VERSION="${BASE}-dev.${SHA}"
        IS_PRERELEASE=1
        NO_PUBLISH=1
        log "no version given; building local dev APKs ($VERSION)"
    fi
fi

TAG="v${VERSION}"

if [ "$UPDATE_CORE" -eq 1 ]; then
    log "updating core submodule to latest remote commit"
    git submodule update --remote core
fi

if [ "$NO_PUBLISH" -eq 0 ]; then
    command -v gh >/dev/null || die "gh CLI is required to publish (install github-cli or pass --no-publish)"
    if git rev-parse "$TAG" >/dev/null 2>&1; then
        die "tag $TAG already exists locally (delete it with: $0 --delete $TAG)"
    fi

    CUR_CODE="$(grep -E 'versionCode\s*=' app/build.gradle.kts | head -n1 | grep -oE '[0-9]+')"
    NEW_CODE=$((CUR_CODE + 1))
    log "bumping app/build.gradle.kts: versionCode $CUR_CODE -> $NEW_CODE, versionName -> \"$VERSION\""

    sed -i -E "s/(versionCode\s*=\s*)[0-9]+/\1${NEW_CODE}/" app/build.gradle.kts
    sed -i -E "s/(versionName\s*=\s*)\"[^\"]+\"/\1\"${VERSION}\"/" app/build.gradle.kts
fi

mkdir -p dist
rm -f "dist/shampoore-${TAG}"*.apk
OUT_APKS=()

if grep -q "SHAMPOORE_STORE_FILE" "$HOME/.gradle/gradle.properties" 2>/dev/null; then
    log "building signed split release APKs ($TAG)..."
    ./gradlew assembleRelease -Pshampoore.target=android/arm64,android/arm,android/amd64
    APK_DIR="app/build/outputs/apk/release"
    SUFFIX="release"
else
    log "warning: SHAMPOORE_STORE_FILE not set in ~/.gradle/gradle.properties; building debug APKs"
    ./gradlew assembleDebug -Pshampoore.target=android/arm64,android/arm,android/amd64
    APK_DIR="app/build/outputs/apk/debug"
    SUFFIX="debug"
fi

for abi in arm64-v8a armeabi-v7a x86_64; do
    src="${APK_DIR}/app-${abi}-${SUFFIX}.apk"
    if [ -f "$src" ]; then
        dst="dist/shampoore-${TAG}-${abi}.apk"
        cp "$src" "$dst"
        OUT_APKS+=("$dst")
        log "APK ready: $dst ($(du -h "$dst" | cut -f1))"
    fi
done

[ ${#OUT_APKS[@]} -gt 0 ] || die "no APKs found in $APK_DIR"

if [ "$NO_PUBLISH" -eq 0 ]; then
    git add -A
    git commit -m "Release $TAG"
    git tag -a "$TAG" -m "Release $TAG"

    log "pushing commit and tag $TAG to origin..."
    git push origin HEAD
    git push origin "$TAG"

    log "creating GitHub release $TAG..."
    GH_ARGS=("$TAG" "${OUT_APKS[@]}" "--title" "shampoore $TAG")
    if [ "$IS_PRERELEASE" -eq 1 ]; then
        GH_ARGS+=("--prerelease")
    fi
    if [ -n "$RELEASE_NOTES" ]; then
        GH_ARGS+=("--notes" "$RELEASE_NOTES")
    else
        GH_ARGS+=("--generate-notes")
    fi
    gh release create "${GH_ARGS[@]}"
    log "done! Published $TAG"
fi
