#!/usr/bin/env bash
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "Usage: scripts/demo-clip.sh recording.mp4 [start-seconds] [length-seconds]"
  echo "Record on the phone first: adb shell screenrecord --size 720x1560 /sdcard/demo.mp4, then adb pull /sdcard/demo.mp4"
  exit 2
fi

input=$1
start=${2:-0}
length=${3:-30}
out=docs/img
mkdir -p "$out"

ffmpeg -y -loglevel error -ss "$start" -t "$length" -i "$input" -an \
  -vf "scale=360:-2:flags=lanczos,fps=30" -c:v libvpx-vp9 -b:v 0 -crf 36 -row-mt 1 "$out/demo.webm"

ffmpeg -y -loglevel error -ss "$start" -t "$length" -i "$input" -an \
  -vf "scale=300:-2:flags=lanczos,fps=12,split[a][b];[a]palettegen=max_colors=96[p];[b][p]paletteuse=dither=bayer:bayer_scale=4" "$out/demo.gif"

ffmpeg -y -loglevel error -ss "$start" -i "$input" -frames:v 1 -vf "scale=360:-2:flags=lanczos" "$out/demo-poster.png"

ls -l "$out/demo.webm" "$out/demo.gif" "$out/demo-poster.png"
