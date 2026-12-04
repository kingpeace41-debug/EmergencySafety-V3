#!/usr/bin/env bash
set -euo pipefail

project=$(pwd)
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
licenses="$project/app/src/main/assets/licenses"
mkdir -p "$licenses"

fetch() {
    curl --fail --silent --show-error --location --retry 3 "$1" -o "$2"
    test -s "$2"
}

sherpa_commit=330609dab49be6ee8b30702918ca7abbbad1286a
fetch "https://github.com/k2-fsa/sherpa-onnx/archive/$sherpa_commit.tar.gz" "$scratch/sherpa.tar.gz"
tar -xzf "$scratch/sherpa.tar.gz" -C "$scratch"
source="$scratch/sherpa-onnx-$sherpa_commit"

# Keep the published Java API, rebuilding only the native libraries for speech recognition.
export ANDROID_NDK="${ANDROID_NDK_LATEST_HOME:?Android NDK is required}"
export BUILD_SHARED_LIBS=OFF
export SHERPA_ONNX_ENABLE_TTS=OFF
export SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF
export SHERPA_ONNX_ONNXRUNTIME_VERSION=1.24.3
for arch in arm64-v8a x86-64; do
    script="$source/build-android-$arch.sh"
    # The upstream arm64 script enables the unused WebSocket component by default.
    if ! grep -q -- '-DSHERPA_ONNX_ENABLE_WEBSOCKET' "$script"; then
        sed -i '/-DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF/s/$/\n    -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF \\/' "$script"
    fi
    (cd "$source" && bash "$script")
done

python3 - "$source" "$project/app/libs/sherpa-onnx-seda.aar" <<'PY'
import pathlib
import sys
import zipfile

source, aar = map(pathlib.Path, sys.argv[1:])
output = aar.with_suffix(".tmp")
with zipfile.ZipFile(aar) as original, zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as rebuilt:
    for entry in original.infolist():
        if not entry.filename.startswith("jni/"):
            rebuilt.writestr(entry, original.read(entry))
    for abi, directory in (("arm64-v8a", "arm64-v8a"), ("x86_64", "x86-64")):
        build = source / ("build-android-" + directory + "-static")
        library = build / "install/lib/libsherpa-onnx-jni.so"
        if not library.is_file():
            raise SystemExit(f"Missing native ASR library for {abi}")
        cache = (build / "CMakeCache.txt").read_text()
        if "SHERPA_ONNX_ENABLE_TTS:BOOL=OFF" not in cache:
            raise SystemExit(f"TTS was enabled for {abi}")
        rebuilt.write(library, f"jni/{abi}/{library.name}")
output.replace(aar)
PY

cp "$source/LICENSE" "$licenses/sherpa-onnx.txt"
# Microsoft ships the version's license and consolidated notices in its PyPI distribution.
# The static Android archive and the Maven AAR do not include those documents.
ort_wheel="https://files.pythonhosted.org/packages/03/4b/f96b46c1866a293ed23ca2cf5e5a63d413ad3a951da60dd877e3c56cbbca/onnxruntime-1.24.3-cp311-cp311-manylinux_2_27_x86_64.manylinux_2_28_x86_64.whl"
fetch "$ort_wheel" "$scratch/onnxruntime.whl"
printf '%s  %s\n' fb56575d7794bf0781156955610c9e651c9504c64d42ec880784b6106244882d "$scratch/onnxruntime.whl" | sha256sum -c -
unzip -p "$scratch/onnxruntime.whl" onnxruntime/LICENSE > "$licenses/onnxruntime.txt"
unzip -p "$scratch/onnxruntime.whl" onnxruntime/ThirdPartyNotices.txt > "$licenses/onnxruntime-notices.txt"

fetch https://www.apache.org/licenses/LICENSE-2.0.txt "$licenses/apache-2.0.txt"
fetch https://creativecommons.org/licenses/by-sa/4.0/legalcode.txt "$licenses/cc-by-sa-4.0.txt"
fetch https://raw.githubusercontent.com/Leaflet/Leaflet/v1.9.4/LICENSE "$licenses/leaflet.txt"
fetch https://opendatacommons.org/licenses/odbl/1-0/index.txt "$licenses/odbl-1.0.txt" ||
    fetch https://raw.githubusercontent.com/spdx/license-list-data/main/text/ODbL-1.0.txt "$licenses/odbl-1.0.txt"

python3 - "$source" "$licenses/native-notices.txt" "$ANDROID_NDK" <<'PY'
import pathlib
import re
import sys

source, output, ndk = map(pathlib.Path, sys.argv[1:])
builds = sorted(source.glob("build-android-*-static"))
seen = set()
with output.open("w") as target:
    for notice in sorted(ndk.glob("NOTICE*")):
        if notice.is_file():
            target.write(f"\n===== Android NDK {notice.name} =====\n\n")
            target.write(notice.read_text(errors="replace"))
            target.write("\n")
    for build in builds:
        deps = build / "_deps"
        for project in sorted(deps.glob("*-src")):
            for path in sorted(project.rglob("*")):
                if not path.is_file() or not re.fullmatch(
                    r"(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE|THIRD.?PARTY.?NOTICES)([._-].*)?",
                    path.name, re.IGNORECASE,
                ):
                    continue
                data = path.read_bytes()
                relative = path.relative_to(deps)
                if (relative, data) in seen:
                    continue
                seen.add((relative, data))
                target.write(f"\n===== {relative} =====\n\n")
                target.write(data.decode("utf-8", errors="replace"))
                target.write("\n")
for required in ("kaldi-native-fbank", "kaldi-decoder", "simple-sentencepiece", "json"):
    if not any(str(path).replace('_', '-').startswith(required) for path, _ in seen):
        raise SystemExit(f"Missing native dependency notices for {required}")
PY
