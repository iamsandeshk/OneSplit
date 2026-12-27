#!/usr/bin/env bash
#
# Builds the SESL9 libraries from their public sources and publishes them to a local Maven
# repository, for machines without a GitHub token that can read GitHub Packages.
#
# The result has the same coordinates and versions as the published packages, so the app's
# Gradle files need no change. See README.md ("Getting the SESL9 libraries").
#
# Needs: JDK 24+ (JAVA_HOME), Android SDK with platform 37 (ANDROID_HOME), git, unzip, curl.
#
# Usage: scripts/build-sesl9.sh [output-repo]      default: ~/.m2/sesl9
set -euo pipefail

OUT="${1:-$HOME/.m2/sesl9}"
WORK="${SESL_WORK_DIR:-$(mktemp -d)}"
# The newest that both upstream builds accept: material's AGP 8.13 breaks on Gradle 9.6.
GRADLE_VERSION=9.5.1
# Pinned: appcompat 1.8.0+1.0.38-sesl9+rev8 and material 1.14.0+1.0.47-sesl9+rev14
ANDROIDX_COMMIT=3305971d6c54d91d35c686e766be2d7beade42d0
MATERIAL_COMMIT=c147277e13fc56575118224ba4fff960157068f4

: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}"
mkdir -p "$OUT" "$WORK"
echo "Working in $WORK, publishing to $OUT"

fetch() { # repo commit
  local dir="$WORK/$1"
  if [ ! -d "$dir/.git" ]; then
    git init -q "$dir"
    git -C "$dir" remote add origin "https://github.com/tribalfs/$1"
  fi
  git -C "$dir" fetch -q --depth 1 origin "$2"
  git -C "$dir" checkout -q -f "$2"
}
fetch sesl-androidx "$ANDROIDX_COMMIT"
fetch sesl-material-components-android "$MATERIAL_COMMIT"

if [ -n "${SESL_GRADLE:-}" ]; then
  GRADLE="$SESL_GRADLE"
else
  GRADLE="$WORK/gradle-$GRADLE_VERSION/bin/gradle"
  if [ ! -x "$GRADLE" ]; then
    curl -fsSL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$WORK/gradle.zip"
    unzip -q "$WORK/gradle.zip" -d "$WORK"
  fi
fi

# The upstream builds insist on a GitHub login even when nothing is fetched with it.
# -Dmaven.repo.local makes mavenLocal() mean $OUT for both reading and publishing.
COMMON=(-Dmaven.repo.local="$OUT" -PghUsername=local -PghAccessToken=local
        # Only the lint-rule modules mix targets when built with a JDK newer than 24.
        -Pkotlin.jvm.target.validation.mode=warning
        --no-configuration-cache --console=plain -q)

# Upstream's version catalogues lag its own manifest by a revision or two. Point every SESL
# reference at the revision being built, so the published POMs are consistent.
python3 -I - "$WORK" <<'PY'
import re, sys
root = sys.argv[1]
manifest = open(f"{root}/sesl-androidx/buildSrc/src/main/kotlin/SeslManifest.kt").read()
versions = {m[0]: "+".join(m[1:]) for m in
            re.findall(r'"androidx\.([\w-]+)" to listOf\("([^"]+)", "([^"]+)", "([^"]+)"', manifest)}
versions["material"] = re.search(
    r"mdcLibraryVersion = '([^']+)'", open(f"{root}/sesl-material-components-android/build.gradle").read())[1]

path = f"{root}/sesl-androidx/gradle/libs.versions.toml"
text = open(path).read()
text = re.sub(r'(module = "sesl\.[\w.]+:([\w-]+)", version = )"[^"]+"',
              lambda m: f'{m[1]}"{versions[m[2]]}"', text)
open(path, "w").write(text)

path = f"{root}/sesl-material-components-android/gradle/libs.versions.toml"
text = open(path).read()
refs = re.findall(r'group = "sesl\.androidx\.\w+", name = "([\w-]+)", version\.ref = "(\w+)"', text)
for module, key in refs:
    text = re.sub(rf'^({key}\s*= )"[^"]+"', lambda m: f'{m[1]}"{versions[module]}"', text, flags=re.M)
open(path, "w").write(text)
PY

# Only the library itself is needed, not its demo app and test modules.
sed -i -E "/^include ':(catalog|testing)/d" "$WORK/sesl-material-components-android/settings.gradle"
# Since Android 16 the SDK manager installs platforms with a minor version in their name.
[ -d "$ANDROID_HOME/platforms/android-37" ] ||
  sed -i "s/compileSdkVersion = 37$/compileSdkVersion = 'android-37.0'/" "$WORK/sesl-material-components-android/build.gradle"

publish_androidx() {
  local tasks=()
  for m in "$@"; do
    tasks+=(":$m:publishGprPublicationToMavenLocal" -x ":$m:javaDocReleaseGeneration")
  done
  (cd "$WORK/sesl-androidx" && "$GRADLE" "${COMMON[@]}" -PuseLocalModules=true "${tasks[@]}")
}

# material needs the base modules, and picker-color needs material, hence three steps.
publish_androidx core customview coordinatorlayout drawerlayout viewpager fragment appcompat \
  recyclerview viewpager2 swiperefreshlayout slidingpanelayout preference indexscroll picker-basic
(cd "$WORK/sesl-material-components-android" &&
  "$GRADLE" "${COMMON[@]}" :lib:publishReleasePublicationToMavenLocal -x :lib:javaDocReleaseGeneration)
publish_androidx picker-color

echo "Done. SESL9 artifacts are in $OUT"
