#!/usr/bin/env bash
# 确保 model-v1 发布包存在，并把它的真实 size / sha256 写入各端清单文件。
# 用法：prepare_models.sh <manifest_path> [<manifest_path> ...]
set -euo pipefail
REPO="byazlle/factory-ledger"
TAG="model-v1"
ASSET="sensevoice-int8.zip"
URL="https://github.com/${REPO}/releases/download/${TAG}/${ASSET}"

info="$(gh release view "$TAG" --repo "$REPO" --json assets \
  --jq ".assets[] | select(.name==\"${ASSET}\") | \"\(.digest) \(.size)\"" 2>/dev/null | head -1 || true)"

if [ -z "$info" ]; then
  echo "model-v1 asset missing, creating..."
  mkdir -p /tmp/prep_model
  curl -L --retry 3 -o /tmp/prep_model/model.tar.bz2 \
    https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2
  tar -xjf /tmp/prep_model/model.tar.bz2 -C /tmp/prep_model
  SRC="$(find /tmp/prep_model -maxdepth 1 -type d -name 'sherpa-onnx-sense-voice-*' | head -1)"
  rm -f /tmp/sensevoice-int8.zip
  (cd "$SRC" && zip -0 -j /tmp/sensevoice-int8.zip model.int8.onnx tokens.txt)
  gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1 || \
    gh release create "$TAG" --repo "$REPO" --title "离线语音包 (SenseVoice int8)" \
      --notes "SenseVoice 中文离线语音包，由 App 后台下载并校验（model.int8.onnx 与 tokens.txt）。"
  gh release upload "$TAG" /tmp/sensevoice-int8.zip --repo "$REPO" --clobber
  sleep 5
  info="$(gh release view "$TAG" --repo "$REPO" --json assets \
    --jq ".assets[] | select(.name==\"${ASSET}\") | \"\(.digest) \(.size)\"" | head -1)"
fi

digest="${info%% *}"
size="${info##* }"
sha="${digest#sha256:}"
echo "model asset: size=${size} sha256=${sha}"

for f in "$@"; do
  mkdir -p "$(dirname "$f")"
  printf '{"url":"%s","size":%s,"sha256":"%s"}\n' "$URL" "$size" "$sha" > "$f"
  echo "wrote $f"
done
