#!/bin/sh
# Makes the stream files of the fake provider again: 10 seconds, cut into 2-second MPEG-TS segments.
# Needs ffmpeg. The picture and the tones are generated, so the files hold nothing from anyone else.
set -eu
out="$(dirname "$0")/src/main/resources/fakeprovider"
segment="-f segment -segment_time 2 -segment_format mpegts"
ffmpeg -loglevel error -y -f lavfi -i testsrc=size=320x180:rate=25 -f lavfi -i sine=frequency=440:duration=9.97 -f lavfi -i sine=frequency=880:duration=9.97 -t 10 \
    -map 0:v -map 1:a -map 2:a -c:v libx264 -profile:v baseline -pix_fmt yuv420p -b:v 120k -g 25 -keyint_min 25 -sc_threshold 0 \
    -c:a aac -b:a 48k -metadata:s:a:0 language=deu -metadata:s:a:1 language=eng $segment "$out/tv%d.ts"
ffmpeg -loglevel error -y -f lavfi -i sine=frequency=330:duration=9.97 -c:a aac -b:a 48k $segment "$out/radio%d.ts"
ffmpeg -loglevel error -y -f lavfi -i color=c=orange:size=64x64 -frames:v 1 "$out/logo.png"
# The movie: 10 minutes in one MP4 file, with its index at the front and a key frame each 2 seconds. 5 pictures a second keep it small.
# It has two sound tracks and two subtitle tracks, German and English. A line of subtitles stands at every moment.
words="$(mktemp -d)"
trap 'rm -rf "$words"' EXIT
for language in "deu Untertitel" "eng Subtitle"; do
    set -- $language
    awk -v word="$2" 'BEGIN { for (i = 0; i < 300; i++) { from = i * 2; to = from + 2
        printf "%d\n00:%02d:%02d,000 --> 00:%02d:%02d,000\n%s %d\n\n", i + 1, from / 60, from % 60, to / 60, to % 60, word, i + 1 } }' > "$words/$1.srt"
done
ffmpeg -loglevel error -y -f lavfi -i testsrc=size=320x180:rate=5 -f lavfi -i sine=frequency=550:sample_rate=44100 \
    -f lavfi -i sine=frequency=770:sample_rate=44100 -i "$words/deu.srt" -i "$words/eng.srt" -t 600 \
    -map 0:v -map 1:a -map 2:a -map 3 -map 4 -c:v libx264 -profile:v baseline -level 1.2 -pix_fmt yuv420p -preset veryslow -crf 36 -g 10 -keyint_min 10 -sc_threshold 0 \
    -c:a aac -b:a:0 16k -b:a:1 8k -ar:a:1 8000 -c:s mov_text -metadata:s:a:0 language=deu -metadata:s:a:1 language=eng -metadata:s:s:0 language=deu -metadata:s:s:1 language=eng \
    -fflags +bitexact -flags:v +bitexact -flags:a +bitexact -movflags +faststart "$out/movie.mp4"
