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
