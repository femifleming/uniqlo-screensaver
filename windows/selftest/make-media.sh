#!/usr/bin/env bash
# Builds a tiny synthetic media folder (test patterns + sine tones, no UNIQLO content) for the
# Windows self-test: UniqloScreensaver.scr /selftest <this media dir> <out dir>
# usage: make-media.sh <out media dir>      (needs ffmpeg)
set -euo pipefail
M="$1"; rm -rf "$M"
mkdir -p "$M"/uniqlock/{season1,season3,season4,sound} "$M"/calendar "$M"/wakeup "$M"/weather "$M"/bgm
vid() {   # vid <input args...> <output.mp4>: H.264 yuv420p like the real media (the output must come last)
  local out="${@: -1}"; local n=$(($# - 1))
  ffmpeg -nostdin -loglevel error -y "${@:1:$n}" -c:v libx264 -preset veryfast -crf 30 -pix_fmt yuv420p -r 24 -an -movflags +faststart "$out"
}
aud() { ffmpeg -nostdin -loglevel error -y -f lavfi -i "sine=f=$1:d=3" -c:a libmp3lame -b:a 32k -ac 1 "$2"; }
vid -f lavfi -i testsrc2=s=960x540:d=5:r=24 "$M/uniqlock/season1/d1.mp4"
vid -f lavfi -i smptehdbars=s=960x540:d=5:r=24 "$M/uniqlock/season1/d2.mp4"
vid -f lavfi -i "life=s=480x270:mold=10:r=24:ratio=0.1:death_color=#C83232:life_color=#00ff00,scale=960:540:flags=neighbor" -t 12 "$M/uniqlock/season1/h.mp4"
# a "germ" clip: grey picture with a black square on top, its white matte below (960x1080)
vid -f lavfi -i "color=c=0xd0d0d0:s=960x540:d=5:r=24,drawbox=x=300:y=200:w=160:h=160:c=black:t=fill" \
    -f lavfi -i "color=c=black:s=960x540:d=5:r=24,drawbox=x=300:y=200:w=160:h=160:c=white:t=fill" \
    -filter_complex "[0][1]vstack" "$M/uniqlock/season3/g1.mp4"
vid -f lavfi -i "testsrc2=s=960x540:d=5:r=24,eq=brightness=-0.3" "$M/uniqlock/season4/n1.mp4"
cp "$M/uniqlock/season1/h.mp4" "$M/uniqlock/season3/h.mp4"
cp "$M/uniqlock/season1/h.mp4" "$M/uniqlock/season4/h.mp4"
cp "$M/uniqlock/season1/d1.mp4" "$M/uniqlock/season4/d1.mp4"
vid -f lavfi -i "testsrc=s=640x360:d=4:r=24" "$M/calendar/001_sep2009_hikari_pro_kobe_tetsujin_project_kobe_hyogo.mp4"
vid -f lavfi -i "rgbtestsrc=s=640x360:d=4:r=24" "$M/wakeup/yu-002.mp4"
for n in sound0 sound1 sound2 soundHourDay3 soundHourNight soundMidNight; do aud 440 "$M/uniqlock/sound/$n.mp3"; done
aud 660 "$M/weather/sunny.mp3"; aud 330 "$M/bgm/bgm_21.mp3"
H=$(for h in $(seq 0 23); do printf '"%s":"h",' "$h"; done); H="{${H%,}}"
cat > "$M/uniqlock/uniqlock.json" <<JSON
{"seasons": {
 "1": {"day": ["d1", "d2"], "night": [], "hour": $H},
 "3": {"day": ["g1"], "night": [], "hour": $H, "germ": ["g1"]},
 "4": {"day": ["d1"], "night": ["n1"], "hour": $H}},
 "sounds": {}}
JSON
echo "self-test media in $M"
