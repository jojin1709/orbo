#!/usr/bin/env bash
#
# Orbo OS Stage 7b - one-pass Linux GSI builder for a fresh Ubuntu 22.04/24.04
# x86_64 host.
#
# STATUS: real-build fixes backported from the first Azure Ubuntu 24.04
# LineageOS 22.2 (lineage_gsi_arm64) build: the v1-alpha system.img was built
# and verified with orbo-installer, but not flashed or booted. This revised
# script itself is bash -n / LF checked only. See README.md for details.
#
# What it does:
#   1. Preflight: Linux x86_64, free disk, RAM, build packages, 8 staged APKs.
#   2. Shallow repo init/sync, local manifest, copy os/vendor-orbo -> vendor/orbo.
#   3. Idempotently inherit vendor/orbo/orbo_gsi.mk from the target product mk.
#   4. source build/envsetup.sh; lunch "$TARGET"; m -j"$JOBS" systemimage.
#   5. SHA-256 + byte size of system.img; OrboOsManifest gen; sign only when
#      --privkey is explicitly supplied.
#   6. Print exact orbo-installer verify/flash commands. It never flashes,
#      never touches a device, never commits APKs or keys.
#
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
DEFAULT_ORBO_DIR="$(cd -- "$SCRIPT_DIR/../.." && pwd -P)"

ORBO_APKS=(
  OrboLauncher.apk
  OrboNotes.apk
  OrboFiles.apk
  OrboGallery.apk
  OrboDialer.apk
  OrboMessages.apk
  OrboStore.apk
  OrboLink.apk
)

# Disk gate is 250 GiB free for a fresh sync, lowered to 200 GiB with
# --skip-sync so incremental resumes with an existing out/ tree succeed.
# Warn below 400 GiB recommended for a full build.
# RAM gate is 15 GiB MemTotal (~16 GB VM; the kernel reserves part of RAM);
# warn below 30 GiB MemTotal (~32 GB recommended for the full build).
MIN_DISK_GIB=250
MIN_DISK_SKIP_SYNC_GIB=200
RECOMMENDED_DISK_GIB=400
MIN_RAM_GIB=15
RECOMMENDED_RAM_GIB=30
DEFAULT_PRODUCT_MK="vendor/lineage/build/target/product/lineage_gsi_arm64.mk"

WORK_DIR="${ORBO_WORK_DIR:-$HOME/orbo-os-build}"
ORBO_DIR="${ORBO_DIR:-$DEFAULT_ORBO_DIR}"
BRANCH="${ORBO_BRANCH:-lineage-22.2}"
TARGET="${ORBO_TARGET:-lineage_gsi_arm64-trunk_staging-userdebug}"
JOBS="${ORBO_JOBS:-$(nproc 2>/dev/null || getconf _NPROCESSORS_ONLN 2>/dev/null || printf '%s' 4)}"
MANIFEST_URL="${ORBO_MANIFEST_URL:-https://github.com/LineageOS/android.git}"
PRODUCT_MK="${ORBO_PRODUCT_MK:-$DEFAULT_PRODUCT_MK}"
OUT_DIR=""
PUBKEY=""
PRIVKEY=""
SKIP_SYNC=0
RELEASE_NAME="Orbo OS GSI"
RELEASE_VERSION="1.0"
IMAGE_URL=""
NOTES=""
declare -a PRODUCTS=()

# Resolved in main()/validate_config().
KIT_DIR=""
LOCAL_MANIFEST_SRC=""
PRODUCT_MK_RESOLVED=""
SYSTEM_IMG=""
SYSTEM_SHA256=""
SYSTEM_SIZE=""
MANIFEST=""
SIG=""
SIGNED=0
OS_ID="unknown"
OS_VERSION_ID="unknown"
OS_PRETTY="unknown"

log() {
  printf '[orbo] %s\n' "$*"
}

warn() {
  printf '[orbo][WARN] %s\n' "$*" >&2
}

die() {
  printf '[orbo][FAIL] %s\n' "$*" >&2
  exit 1
}

usage_error() {
  printf 'build-gsi.sh: %s\n\nRun --help for usage.\n' "$*" >&2
  exit 2
}

need_val() {
  local opt="${1:-}"
  if (( $# < 2 )) || [[ -z "${2:-}" ]]; then
    usage_error "$opt needs a value"
  fi
}

usage() {
  cat <<'EOF'
Usage: build-gsi.sh [OPTIONS]

Build a LineageOS/AOSP GSI system.img with the Orbo layer and generate an
orbo-os-image/v1 manifest on an Ubuntu 22.04/24.04 x86_64 host.

STATUS: real-build fixes backported from the first LineageOS 22.2
lineage_gsi_arm64 build (v1-alpha system.img built and verified with
orbo-installer; not flashed or booted). See os/vendor-orbo/README.md.

Options:
  --work-dir DIR        Build tree and output root (default: $HOME/orbo-os-build;
                        env ORBO_WORK_DIR). Created if missing.
  --orbo-dir DIR        Main orbo checkout containing os/vendor-orbo, os/
                        OrboOsManifest.java and tools/catalog/CatalogTool.java
                        (default: the checkout this script lives in; env ORBO_DIR).
  --branch BRANCH       Manifest branch to sync (default: lineage-22.2).
  --target TARGET       Lunch combo <product>-<release>-<variant>
                        (default: lineage_gsi_arm64-trunk_staging-userdebug).
  --jobs N, -j N        Parallel jobs (default: nproc; env ORBO_JOBS).
  --pubkey FILE         ECDSA P-256 public key file (PEM/DER/base64/SEC1)
                        used in the printed orbo-installer verify/flash commands.
  --privkey FILE        Sign the generated manifest with CatalogTool.java
                        using an unencrypted PKCS#8 ECDSA P-256 key (PEM or
                        DER). Omit to leave the manifest unsigned and print the
                        exact signing command. Keep keys offline; never in git/repo.
  --skip-sync           Reuse an existing synced tree in --work-dir; skip
                        repo init/sync (still installs manifest, kit, inherit
                        line and builds).
  --manifest-url URL    Manifest repository (default:
                        https://github.com/LineageOS/android.git; env ORBO_MANIFEST_URL).
  --product-mk FILE     Target product makefile (absolute or relative to
                        --work-dir; default:
                        vendor/lineage/build/target/product/lineage_gsi_arm64.mk;
                        env ORBO_PRODUCT_MK).
  --out-dir DIR         Where orbo-os.json (+ .sig) goes (default:
                        <work-dir>/orbo-out). Must not already contain one.
  --name NAME           Manifest release name (default: "Orbo OS GSI").
  --version VERSION     Manifest release version (default: 1.0).
  --product NAME        Optional fastboot product allowlist entry for the
                        manifest (repeatable; omit for a generic image).
  --image-url URL       Optional HTTPS image URL recorded in the manifest.
  --notes TEXT          Optional manifest notes.
  -h, --help            Show this help and exit.

Preflight:
  - Linux x86_64; warns if the OS is not Ubuntu 22.04/24.04.
  - Free disk on --work-dir: fails below 250 GiB (200 GiB with --skip-sync),
    warns below 400 GiB.
  - RAM: fails below 15 GiB MemTotal (~16 GB VM), warns below 30 GiB (~32 GB).
  - Commands: git repo python3 java(17+) zip curl bc bison flex gperf git-lfs
    and libncurses5 (on Ubuntu 24.04, where libncurses5 is not packaged,
    accepts libncurses-dev / libncurses.so.6 with a warning).
  - All 8 Orbo APKs staged in <orbo-dir>/os/vendor-orbo/prebuilts/apk/.

Steps:
  1. repo init -u URL -b BRANCH --depth=1 -g default,-darwin,-x86,-riscv64,-notdefault
  2. Copy local_manifests/orbo_treble.xml to .repo/local_manifests/ with the
     placeholder vendor/orbo <project> removed (no remove-project entries);
     repo sync -c -jJOBS --force-sync --no-clone-bundle --no-tags.
  3. Copy os/vendor-orbo/ (including the staged APKs) to vendor/orbo/.
  4. Append $(call inherit-product, vendor/orbo/orbo_gsi.mk) to the target
     product makefile once (idempotent).
  5. source build/envsetup.sh; lunch "$TARGET"; m -jJOBS systemimage.
  6. sha256sum + stat system.img; java os/OrboOsManifest.java gen ...;
     optional CatalogTool.java sign only with --privkey.
  7. Print exact orbo-installer verify and flash commands; never flashes.
EOF
}

parse_args() {
  while (( $# > 0 )); do
    # Accept --flag=value as well as --flag value.
    if [[ "$1" == --*=* ]]; then
      local split_key="${1%%=*}"
      local split_val="${1#*=}"
      shift
      set -- "$split_key" "$split_val" "$@"
    fi
    case "$1" in
      --work-dir) need_val "$@"; WORK_DIR="$2"; shift 2 ;;
      --orbo-dir) need_val "$@"; ORBO_DIR="$2"; shift 2 ;;
      --branch) need_val "$@"; BRANCH="$2"; shift 2 ;;
      --target) need_val "$@"; TARGET="$2"; shift 2 ;;
      --jobs|-j) need_val "$@"; JOBS="$2"; shift 2 ;;
      --pubkey) need_val "$@"; PUBKEY="$2"; shift 2 ;;
      --privkey) need_val "$@"; PRIVKEY="$2"; shift 2 ;;
      --skip-sync) SKIP_SYNC=1; shift ;;
      --manifest-url) need_val "$@"; MANIFEST_URL="$2"; shift 2 ;;
      --product-mk) need_val "$@"; PRODUCT_MK="$2"; shift 2 ;;
      --out-dir) need_val "$@"; OUT_DIR="$2"; shift 2 ;;
      --name) need_val "$@"; RELEASE_NAME="$2"; shift 2 ;;
      --version) need_val "$@"; RELEASE_VERSION="$2"; shift 2 ;;
      --product) need_val "$@"; PRODUCTS+=("$2"); shift 2 ;;
      --image-url) need_val "$@"; IMAGE_URL="$2"; shift 2 ;;
      --notes) need_val "$@"; NOTES="$2"; shift 2 ;;
      -h|--help) usage; exit 0 ;;
      --)
        shift
        if (( $# > 0 )); then usage_error "unexpected argument: $1"; fi
        ;;
      -*) usage_error "unknown option: $1" ;;
      *) usage_error "unexpected argument: $1" ;;
    esac
  done
}

detect_os() {
  if [[ -r /etc/os-release ]]; then
    OS_ID="$(awk -F= '$1 == "ID" { v=$2; gsub(/"/, "", v); print v; exit }' /etc/os-release)"
    OS_VERSION_ID="$(awk -F= '$1 == "VERSION_ID" { v=$2; gsub(/"/, "", v); print v; exit }' /etc/os-release)"
    OS_PRETTY="$(awk -F= '$1 == "PRETTY_NAME" { v=$0; sub(/^[^=]*=/, "", v); gsub(/"/, "", v); print v; exit }' /etc/os-release)"
    [[ -n "$OS_ID" ]] || OS_ID="unknown"
    [[ -n "$OS_VERSION_ID" ]] || OS_VERSION_ID="unknown"
    [[ -n "$OS_PRETTY" ]] || OS_PRETTY="$OS_ID $OS_VERSION_ID"
  fi
}

validate_config() {
  [[ -n "$BRANCH" && "$BRANCH" != *[[:space:]]* ]] || usage_error "--branch must be a non-empty branch name without spaces"
  [[ -n "$TARGET" && "$TARGET" != *[[:space:]]* ]] || usage_error "--target must be one lunch combo without spaces"
  [[ "$TARGET" == *-*-* ]] || usage_error "--target must look like <product>-<release>-<variant> (for example lineage_gsi_arm64-trunk_staging-userdebug)"
  case "$TARGET" in
    *-userdebug|*-eng)
      warn "TARGET $TARGET is a DEVELOPER TESTING build variant (not a user build): root over ADB is possible, and this GSI is signed with local development keys. Do not use it as a daily or security-sensitive device."
      ;;
  esac
  [[ "$JOBS" =~ ^[1-9][0-9]*$ ]] || usage_error "--jobs must be a positive integer (got '$JOBS')"
  [[ -n "$RELEASE_NAME" ]] || usage_error "--name must not be empty"
  [[ -n "$RELEASE_VERSION" ]] || usage_error "--version must not be empty"
  [[ -n "$MANIFEST_URL" ]] || usage_error "--manifest-url must not be empty"
  [[ -n "$WORK_DIR" ]] || usage_error "--work-dir must not be empty"
  [[ "$WORK_DIR" != "/" ]] || usage_error "--work-dir must not be /"
  mkdir -p -- "$WORK_DIR"
  WORK_DIR="$(cd -- "$WORK_DIR" && pwd -P)"

  [[ -d "$ORBO_DIR" ]] || die "Orbo checkout not found: $ORBO_DIR (pass --orbo-dir /path/to/orbo)"
  ORBO_DIR="$(cd -- "$ORBO_DIR" && pwd -P)"
  KIT_DIR="$ORBO_DIR/os/vendor-orbo"
  LOCAL_MANIFEST_SRC="$KIT_DIR/local_manifests/orbo_treble.xml"
  [[ -d "$KIT_DIR" ]] || die "Missing kit directory: $KIT_DIR"
  [[ -f "$KIT_DIR/Android.bp" ]] || die "Missing kit file: $KIT_DIR/Android.bp"
  [[ -f "$KIT_DIR/orbo_gsi.mk" ]] || die "Missing kit file: $KIT_DIR/orbo_gsi.mk"
  [[ -f "$LOCAL_MANIFEST_SRC" ]] || die "Missing local manifest: $LOCAL_MANIFEST_SRC"
  [[ -f "$ORBO_DIR/os/OrboOsManifest.java" ]] || die "Missing manifest tool: $ORBO_DIR/os/OrboOsManifest.java"
  [[ -f "$ORBO_DIR/tools/catalog/CatalogTool.java" ]] || die "Missing signing tool: $ORBO_DIR/tools/catalog/CatalogTool.java"

  if [[ -z "$OUT_DIR" ]]; then
    OUT_DIR="$WORK_DIR/orbo-out"
  elif [[ "$OUT_DIR" != /* ]]; then
    OUT_DIR="$PWD/$OUT_DIR"
  fi
  MANIFEST="$OUT_DIR/orbo-os.json"
  SIG="$MANIFEST.sig"
  [[ ! -e "$MANIFEST" ]] || die "Manifest already exists: $MANIFEST (move it or pass a fresh --out-dir; refusing to overwrite)"
  [[ ! -e "$SIG" ]] || die "Signature already exists: $SIG (move it or pass a fresh --out-dir; refusing to overwrite)"

  if [[ -n "$PUBKEY" ]]; then
    [[ -f "$PUBKEY" && -r "$PUBKEY" ]] || die "--pubkey is not a readable file: $PUBKEY"
    PUBKEY="$(readlink -f -- "$PUBKEY")"
  fi
  if [[ -n "$PRIVKEY" ]]; then
    [[ -f "$PRIVKEY" && -r "$PRIVKEY" ]] || die "--privkey is not a readable file: $PRIVKEY"
    PRIVKEY="$(readlink -f -- "$PRIVKEY")"
    if [[ "$PRIVKEY" == "$ORBO_DIR"/* ]]; then
      die "--privkey must stay outside the orbo repository (got a path inside $ORBO_DIR)"
    fi
    if [[ "$PRIVKEY" == "$WORK_DIR/vendor/orbo"/* ]]; then
      die "--privkey must stay outside the build tree's vendor/orbo copy"
    fi
    if [[ "$PRIVKEY" == "$WORK_DIR"/* ]]; then
      warn "--privkey is inside $WORK_DIR; keep offline signing keys outside the build tree when possible"
    fi
    local key_mode
    key_mode="$(stat -c '%a' -- "$PRIVKEY" 2>/dev/null || true)"
    if [[ -n "$key_mode" && "$key_mode" != *00 ]]; then
      warn "Private key file $PRIVKEY has permissions $key_mode (recommended: 600)"
    fi
  fi
}

check_host() {
  local kernel arch
  kernel="$(uname -s)"
  arch="$(uname -m)"
  if [[ "$kernel" != "Linux" ]]; then
    die "Linux is required (found $kernel); run this on an Ubuntu 22.04/24.04 x86_64 builder"
  fi
  case "$arch" in
    x86_64|amd64) ;;
    *) die "x86_64 Linux is required (found $arch)" ;;
  esac
  log "Host: $OS_PRETTY ($kernel $arch)"
  if [[ "$OS_ID" == "ubuntu" && ( "$OS_VERSION_ID" == "22.04" || "$OS_VERSION_ID" == "24.04" ) ]]; then
    :
  elif [[ "$OS_ID" == "ubuntu" || "$OS_ID" == "debian" ]]; then
    warn "Intended hosts are Ubuntu 22.04/24.04; continuing on $OS_PRETTY"
  else
    warn "This script targets Ubuntu 22.04/24.04; continuing on $OS_PRETTY but packages may differ"
  fi
}

check_disk() {
  local free_kb free_gib min_disk_gib gate_note min_kb rec_kb
  free_kb="$(df -Pk -- "$WORK_DIR" | awk 'NR == 2 { print $4 }')"
  [[ "$free_kb" =~ ^[0-9]+$ ]] || die "Could not read free disk space for $WORK_DIR"
  free_gib="$(( free_kb / 1048576 ))"
  if (( SKIP_SYNC == 1 )); then
    min_disk_gib="$MIN_DISK_SKIP_SYNC_GIB"
    gate_note=", --skip-sync"
  else
    min_disk_gib="$MIN_DISK_GIB"
    gate_note=""
  fi
  min_kb="$(( min_disk_gib * 1048576 ))"
  rec_kb="$(( RECOMMENDED_DISK_GIB * 1048576 ))"
  log "Free disk on $WORK_DIR: ${free_gib} GiB (gate ${min_disk_gib} GiB${gate_note}; recommended ${RECOMMENDED_DISK_GIB} GiB)"
  if (( free_kb < min_kb )); then
    die "Only ${free_gib} GiB free on $WORK_DIR; at least ${min_disk_gib} GiB free is required for a LineageOS/AOSP build"
  fi
  if (( free_kb < rec_kb )); then
    warn "Only ${free_gib} GiB free; ${RECOMMENDED_DISK_GIB} GiB or more is recommended for a full build with out/"
  fi
}

check_ram() {
  local mem_kb mem_gib min_kb rec_kb
  mem_kb="$(awk '/^MemTotal:/ { print $2; exit }' /proc/meminfo 2>/dev/null || true)"
  [[ "$mem_kb" =~ ^[0-9]+$ ]] || die "Could not read MemTotal from /proc/meminfo"
  mem_gib="$(( mem_kb / 1048576 ))"
  min_kb="$(( MIN_RAM_GIB * 1048576 ))"
  rec_kb="$(( RECOMMENDED_RAM_GIB * 1048576 ))"
  log "RAM: ${mem_gib} GiB MemTotal (gate ${MIN_RAM_GIB} GiB ~ 16 GB VM; recommended ${RECOMMENDED_RAM_GIB} GiB ~ 32 GB VM)"
  if (( mem_kb < min_kb )); then
    die "Only ${mem_gib} GiB RAM detected; at least ~16 GB is required (32 GB recommended)"
  fi
  if (( mem_kb < rec_kb )); then
    warn "Only ${mem_gib} GiB RAM detected; 32 GB or more is recommended or Soong/Ninja link jobs may thrash swap"
  fi
}

check_packages() {
  local -a missing=()
  local -a apt_pkgs=()
  local cmd ldconfig_bin="" java_missing=0 jv="" major=""
  for cmd in git repo python3 java zip curl bc bison flex gperf git-lfs; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
      missing+=("$cmd")
      if [[ "$cmd" == "java" ]]; then
        apt_pkgs+=("openjdk-17-jdk-headless")
        java_missing=1
      else
        apt_pkgs+=("$cmd")
      fi
    fi
  done
  if (( java_missing == 0 )); then
    jv="$(java -version 2>&1 | sed -n '1p' || true)"
    if [[ "$jv" =~ \"([0-9]+) ]]; then
      major="${BASH_REMATCH[1]}"
    fi
    if [[ -z "$major" ]] || (( major < 17 )); then
      missing+=("java>=17 (found: ${jv:-unknown})")
      apt_pkgs+=("openjdk-17-jdk-headless")
    else
      log "java: $jv"
    fi
  fi

  if command -v ldconfig >/dev/null 2>&1; then
    ldconfig_bin="$(command -v ldconfig)"
  elif [[ -x /sbin/ldconfig ]]; then
    ldconfig_bin="/sbin/ldconfig"
  fi

  # Avoid `producer | grep -q` under pipefail: grep -q exits on first match
  # and can make the producer fail with SIGPIPE. `grep ... >/dev/null` consumes
  # the full stream.
  local lib5_ok=0
  if command -v dpkg-query >/dev/null 2>&1; then
    if dpkg-query -W -f='${Status}' libncurses5 2>/dev/null | grep 'install ok installed' >/dev/null; then
      lib5_ok=1
    fi
  fi
  if (( lib5_ok == 0 )) && [[ -n "$ldconfig_bin" ]]; then
    if "$ldconfig_bin" -p 2>/dev/null | grep 'libncurses\.so\.5' >/dev/null; then
      lib5_ok=1
    fi
  fi
  if (( lib5_ok == 0 )); then
    if [[ "$OS_ID" == "ubuntu" && "$OS_VERSION_ID" == 24.* ]]; then
      # Ubuntu 24.04 (noble) no longer packages libncurses5.
      local alt_ok=0
      if command -v dpkg-query >/dev/null 2>&1; then
        if dpkg-query -W -f='${Status}' libncurses-dev 2>/dev/null | grep 'install ok installed' >/dev/null; then
          alt_ok=1
        fi
      fi
      if (( alt_ok == 0 )) && [[ -n "$ldconfig_bin" ]]; then
        if "$ldconfig_bin" -p 2>/dev/null | grep 'libncurses\.so\.6' >/dev/null; then
          alt_ok=1
        fi
      fi
      if (( alt_ok == 1 )); then
        warn "libncurses5 is not packaged on Ubuntu 24.04; accepting libncurses-dev / libncurses.so.6 instead"
      else
        missing+=("libncurses5 (not packaged on Ubuntu 24.04; install libncurses-dev)")
        apt_pkgs+=("libncurses-dev")
      fi
    else
      missing+=("libncurses5")
      apt_pkgs+=("libncurses5")
    fi
  fi

  if (( ${#missing[@]} > 0 )); then
    printf '[orbo][FAIL] Missing required build tools/packages:\n' >&2
    for cmd in "${missing[@]}"; do
      printf '  - %s\n' "$cmd" >&2
    done
    printf '\nSuggested install on Ubuntu/Debian:\n  sudo apt-get update\n  sudo apt-get install -y' >&2
    printf ' %q' "${apt_pkgs[@]}" >&2
    printf '\n' >&2
    cat >&2 <<'EOF'
Notes:
  - `repo` is the Google repo launcher; if apt has no `repo` package, install it
    into ~/bin and make sure ~/bin is on PATH.
  - java must be JDK 17+ (used by OrboOsManifest/CatalogTool single-file launch).
  - Ubuntu 24.04 dropped libncurses5; libncurses-dev is accepted there.
  - git-lfs is required so external/chromium-webview checks out real files
    instead of 130-byte LFS pointers.
EOF
    exit 1
  fi
  log "Build packages OK: git repo python3 java(17+) zip curl bc bison flex gperf git-lfs libncurses5"
}

check_apks() {
  local -a missing=()
  local apk
  for apk in "${ORBO_APKS[@]}"; do
    if [[ ! -s "$KIT_DIR/prebuilts/apk/$apk" ]]; then
      missing+=("$apk")
    fi
  done
  if (( ${#missing[@]} > 0 )); then
    printf '[orbo][FAIL] Missing staged APK(s) in %s:\n' "$KIT_DIR/prebuilts/apk" >&2
    for apk in "${missing[@]}"; do
      printf '  - %s\n' "$apk" >&2
    done
    cat >&2 <<'EOF'
Stage all 8 APKs first (APKs and keys are never committed to git):
  - on Windows: run os/vendor-orbo/pack-apks.ps1 (or -SkipBuild after Gradle builds)
  - or copy signed APKs named OrboLauncher.apk ... OrboLink.apk into
    os/vendor-orbo/prebuilts/apk/ and copy that directory to the builder.
Presigned APKs must be signed consistently; debug APKs are for local validation
images only, not a release GSI.
EOF
    exit 1
  fi
  log "Staged APKs OK: 8/8 in $KIT_DIR/prebuilts/apk"
}

install_local_manifest() {
  if [[ ! -d "$WORK_DIR/.repo" ]]; then
    warn "No .repo directory in $WORK_DIR; skipping local manifest copy (snapshot or --skip-sync tree?)"
    return 0
  fi
  local dst_dir="$WORK_DIR/.repo/local_manifests"
  local dst="$dst_dir/orbo_treble.xml"
  mkdir -p -- "$dst_dir"
  cp -- "$LOCAL_MANIFEST_SRC" "$dst"
  # The sample's <project path="vendor/orbo" name="orbo-vendor"> is a
  # placeholder for a standalone repo that does not exist. This script copies
  # the kit into vendor/orbo itself, so drop only that project (and its remote).
  # There are no remove-project entries: removing Trebuchet/Browser2/Gallery2/
  # Music broke lineage-22.2 Soong builds (missing flags lib / Browser2).
  python3 - "$dst" <<'PY'
import os
import sys
import tempfile
import xml.etree.ElementTree as ET

path = sys.argv[1]
tree = ET.parse(path)
root = tree.getroot()
removed_project = False
for project in list(root.findall("project")):
    if project.get("path") == "vendor/orbo":
        root.remove(project)
        removed_project = True
if removed_project:
    for remote in list(root.findall("remote")):
        if remote.get("name") == "orbo":
            root.remove(remote)
if hasattr(ET, "indent"):
    ET.indent(tree, space="    ")
tmp_dir = os.path.dirname(os.path.abspath(path))
fd, tmp_path = tempfile.mkstemp(prefix=".orbo_treble.", suffix=".xml", dir=tmp_dir)
os.close(fd)
try:
    tree.write(tmp_path, encoding="UTF-8", xml_declaration=True)
    os.replace(tmp_path, path)
except BaseException:
    try:
        os.unlink(tmp_path)
    except OSError:
        pass
    raise
PY
  log "Installed local manifest: $dst (placeholder vendor/orbo project removed; no remove-project entries)"
}

copy_kit() {
  mkdir -p -- "$WORK_DIR/vendor/orbo"
  cp -a -- "$KIT_DIR/." "$WORK_DIR/vendor/orbo/"
  [[ -f "$WORK_DIR/vendor/orbo/Android.bp" && -f "$WORK_DIR/vendor/orbo/orbo_gsi.mk" ]] || die "Kit copy failed: vendor/orbo is incomplete"
  local apk
  for apk in "${ORBO_APKS[@]}"; do
    [[ -s "$WORK_DIR/vendor/orbo/prebuilts/apk/$apk" ]] || die "Kit copy failed: missing vendor/orbo/prebuilts/apk/$apk"
  done
  log "Copied kit -> $WORK_DIR/vendor/orbo (8 APKs copied as build inputs; never committed)"
}

prepare_tree() {
  if (( SKIP_SYNC == 1 )); then
    log "--skip-sync: reusing existing tree at $WORK_DIR (no repo init/sync)"
    [[ -f "$WORK_DIR/build/envsetup.sh" ]] || die "--skip-sync needs an existing synced tree; missing $WORK_DIR/build/envsetup.sh"
    install_local_manifest
  else
    cd -- "$WORK_DIR"
    log "repo init -u $MANIFEST_URL -b $BRANCH --depth=1 -g default,-darwin,-x86,-riscv64,-notdefault"
    repo init -u "$MANIFEST_URL" -b "$BRANCH" --depth=1 -g "default,-darwin,-x86,-riscv64,-notdefault"
    install_local_manifest
    log "repo sync -c -j$JOBS --force-sync --no-clone-bundle --no-tags"
    repo sync -c -j"$JOBS" --force-sync --no-clone-bundle --no-tags
  fi
  [[ -f "$WORK_DIR/build/envsetup.sh" ]] || die "Synced tree is missing $WORK_DIR/build/envsetup.sh"
  copy_kit
}

inject_orbo_inherit() {
  local mk="$PRODUCT_MK"
  if [[ "$mk" != /* ]]; then
    mk="$WORK_DIR/$mk"
  fi
  [[ -f "$mk" ]] || die "--product-mk not found: $mk (default: $DEFAULT_PRODUCT_MK; pass --product-mk <path>)"
  mk="$(readlink -f -- "$mk")"
  PRODUCT_MK_RESOLVED="$mk"
  local inherit_line='$(call inherit-product, vendor/orbo/orbo_gsi.mk)'
  if grep -v '^[[:space:]]*#' -- "$mk" | grep -F -- "$inherit_line" >/dev/null; then
    log "Product makefile already inherits vendor/orbo/orbo_gsi.mk: $mk"
  else
    if [[ -s "$mk" && -n "$(tail -c 1 -- "$mk")" ]]; then
      printf '\n' >> "$mk"
    fi
    printf '\n# Orbo OS Stage 7b integration (appended idempotently by vendor/orbo/build-gsi.sh)\n%s\n' "$inherit_line" >> "$mk"
    log "Injected inherit-product line into $mk"
  fi
  log "Target product makefile: $mk"
}

build_image() {
  cd -- "$WORK_DIR"
  log "Sourcing build/envsetup.sh and selecting lunch combo: $TARGET"
  # AOSP/LineageOS envsetup, lunch and m are not nounset-clean; keep -e and
  # pipefail, but leave nounset off for the whole envsetup/build sequence.
  set +u
  # shellcheck disable=SC1091
  source build/envsetup.sh
  lunch "$TARGET" || die "lunch failed for target '$TARGET' (check 'lunch --help', list_release_configs and list_products in the synced tree)"
  log "Running m -j$JOBS systemimage"
  m -j"$JOBS" systemimage || die "m -j$JOBS systemimage failed"
  set -u
  log "Build finished (m systemimage returned 0)"
}

find_system_image() {
  local product_out="${ANDROID_PRODUCT_OUT:-}"
  local candidate=""
  if [[ -n "$product_out" ]]; then
    if [[ -s "$product_out/system.img" ]]; then
      candidate="$product_out/system.img"
    elif [[ -s "$product_out/system/system.img" ]]; then
      candidate="$product_out/system/system.img"
    fi
  fi
  if [[ -z "$candidate" && -d "$WORK_DIR/out/target/product" ]]; then
    candidate="$(find "$WORK_DIR/out/target/product" -type f -name system.img -printf '%T@ %p\n' 2>/dev/null | sort -nr | sed -n '1s/^[^ ]* //p' || true)"
  fi
  if [[ -z "$candidate" || ! -s "$candidate" ]]; then
    die "m systemimage returned 0 but system.img was not found (looked in ${product_out:-$WORK_DIR/out/target/product/<product>}/system.img and system/system.img)"
  fi
  SYSTEM_IMG="$(readlink -f -- "$candidate")"
}

package_manifest() {
  find_system_image
  local sha size
  sha="$(sha256sum -- "$SYSTEM_IMG" | awk '{ print $1 }')"
  size="$(stat -c '%s' -- "$SYSTEM_IMG")"
  [[ "$sha" =~ ^[0-9a-f]{64}$ ]] || die "Unexpected sha256sum output: $sha"
  [[ "$size" =~ ^[1-9][0-9]*$ ]] || die "Unexpected system.img size: $size"
  SYSTEM_SHA256="$sha"
  SYSTEM_SIZE="$size"
  log "system.img: $SYSTEM_IMG"
  log "SHA-256: $sha"
  log "Size: $size bytes"

  mkdir -p -- "$OUT_DIR"
  local variant_note=""
  case "$TARGET" in
    *-userdebug|*-eng) variant_note=" [DEVELOPER TESTING BUILD: userdebug/eng variant, root over ADB possible; not a daily/secure build]" ;;
  esac
  local notes="${NOTES:-Orbo OS Stage 7b build from branch $BRANCH, target $TARGET (build-gsi.sh)${variant_note}}"
  local -a gen_args=(gen --image "$SYSTEM_IMG" --name "$RELEASE_NAME" --version "$RELEASE_VERSION" --out "$MANIFEST" --notes "$notes")
  local p
  for p in "${PRODUCTS[@]}"; do
    gen_args+=(--product "$p")
  done
  if [[ -n "$IMAGE_URL" ]]; then
    gen_args+=(--image-url "$IMAGE_URL")
  fi
  log "Generating orbo-os-image/v1 manifest: $MANIFEST"
  java "$ORBO_DIR/os/OrboOsManifest.java" "${gen_args[@]}"
  [[ -s "$MANIFEST" ]] || die "Manifest was not written: $MANIFEST"
  grep -Fq "\"sha256\": \"$sha\"" -- "$MANIFEST" || die "Manifest SHA-256 does not match system.img"
  grep -Fq "\"size\": $size" -- "$MANIFEST" || die "Manifest size does not match system.img"

  if [[ -n "$PRIVKEY" ]]; then
    log "Signing manifest with --privkey (key is read in place; never copied or logged)"
    java "$ORBO_DIR/tools/catalog/CatalogTool.java" sign --catalog "$MANIFEST" --key "$PRIVKEY" --out "$SIG"
    [[ -s "$SIG" ]] || die "Signing did not produce: $SIG"
    SIGNED=1
  else
    SIGNED=0
    log "Manifest left unsigned (no --privkey supplied)"
  fi
}

print_next_steps() {
  local state="unsigned"
  if (( SIGNED == 1 )); then
    state="signed"
  fi
  local q_image q_manifest q_sig q_pub q_key_tool
  q_image="$(printf '%q' "$SYSTEM_IMG")"
  q_manifest="$(printf '%q' "$MANIFEST")"
  q_sig="$(printf '%q' "$SIG")"
  q_key_tool="$(printf '%q' "$ORBO_DIR/tools/catalog/CatalogTool.java")"
  if [[ -n "$PUBKEY" ]]; then
    q_pub="$(printf '%q' "$PUBKEY")"
  else
    q_pub="<pubkey-file-or-base64>"
  fi

  printf '\n'
  printf '== Orbo OS build output ==\n'
  printf 'Branch/target: %s / %s\n' "$BRANCH" "$TARGET"
  case "$TARGET" in
    *-userdebug|*-eng)
      printf 'Build type:    DEVELOPER TESTING BUILD (userdebug/eng: root over ADB possible; local development keys; not for daily/secure use)\n'
      ;;
  esac
  printf 'Tree:          %s\n' "$WORK_DIR"
  printf 'Product mk:    %s\n' "$PRODUCT_MK_RESOLVED"
  printf 'system.img:    %s\n' "$SYSTEM_IMG"
  printf 'SHA-256:       %s\n' "$SYSTEM_SHA256"
  printf 'Size:          %s bytes\n' "$SYSTEM_SIZE"
  printf 'Manifest:      %s (%s)\n' "$MANIFEST" "$state"
  if (( SIGNED == 1 )); then
    printf 'Signature:     %s\n' "$SIG"
  else
    printf '\nManifest is unsigned. Sign it offline with the Orbo key (never commit keys):\n'
    printf '  java %s sign --catalog %s --key <path-to-offline-private-key.pem> --out %s\n' "$q_key_tool" "$q_manifest" "$q_sig"
  fi
  printf '\nVerify the image and manifest before touching a device:\n'
  printf '  orbo-installer verify --manifest %s --sig %s --pubkey %s --image %s\n' "$q_manifest" "$q_sig" "$q_pub" "$q_image"
  printf '\nFlash a spare, unlocked, Treble arm64 device from fastboot/fastbootd (never the daily phone):\n'
  printf '  orbo-installer flash --image %s --manifest %s --sig %s --pubkey %s [--serial <serial>] [--reboot]\n' "$q_image" "$q_manifest" "$q_sig" "$q_pub"
  printf '\nThis script built and packaged the image only. It did not verify with orbo-installer, flash or boot any device.\n'
  if [[ -z "$PUBKEY" ]]; then
    warn "--pubkey was not supplied; the verify/flash commands show <pubkey-file-or-base64> for you to fill in"
  fi
}

main() {
  parse_args "$@"
  detect_os
  validate_config
  check_host
  check_disk
  check_ram
  check_packages
  check_apks
  prepare_tree
  inject_orbo_inherit
  build_image
  package_manifest
  print_next_steps
}

main "$@"
