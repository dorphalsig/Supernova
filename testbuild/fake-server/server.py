#!/usr/bin/env python3
"""A made-up XC provider for trying the test app. Needs ffmpeg. All names and data are invented.

Usage: python3 server.py <work folder> [port]     Login: testuser / testpass, one connection.
In the Android emulator the server address is http://10.0.2.2:<port>.
"""
import base64, datetime, json, os, subprocess, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

WORK = sys.argv[1]
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8899
USER, PASSWORD = "testuser", "testpass"
active, lock = 0, threading.Lock()


def media():
    os.makedirs(WORK, exist_ok=True)
    video = ["-f", "lavfi", "-i", "testsrc=size=320x180:rate=25", "-f", "lavfi", "-i", "sine=frequency=440", "-t", "60",
             "-c:v", "libx264", "-preset", "ultrafast", "-profile:v", "baseline", "-pix_fmt", "yuv420p", "-g", "25"]
    for name, extra in (("aac.ts", ["-c:a", "aac", "-f", "mpegts"]), ("mp2.ts", ["-c:a", "mp2", "-f", "mpegts"]),
                        ("movie.mp4", ["-c:a", "aac", "-movflags", "+faststart"]), ("movie.mkv", ["-c:a", "ac3"]),
                        ("hls.m3u8", ["-c:a", "aac", "-f", "hls", "-hls_time", "4", "-hls_playlist_type", "vod"]),
                        ("logo.png", None)):
        path = os.path.join(WORK, name)
        if os.path.exists(path):
            continue
        args = video + extra if extra else ["-f", "lavfi", "-i", "color=c=orange:size=64x64", "-frames:v", "1"]
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", *args, path], check=True)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, body, kind="application/json", code=200):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(url.query).items()}
        parts = url.path.strip("/").split("/")
        base = f"http://{self.headers['Host']}"
        if parts[0] in ("player_api.php", "xmltv.php"):
            if (q.get("username"), q.get("password")) != (USER, PASSWORD):
                return self.send(b"", code=403)
            if parts[0] == "xmltv.php":
                return self.send(guide().encode(), "text/xml")
            return self.send(json.dumps(api(q, base)).encode())
        if parts[0] == "logo":
            return self.file("logo.png", "image/png")
        if len(parts) == 4 and parts[1:3] == [USER, PASSWORD]:
            return self.stream(parts[0], parts[3])
        if parts[0].startswith("hls"):
            return self.file(parts[0], "video/mp2t")
        self.send(b"", code=404)

    def file(self, name, kind):
        path = os.path.join(WORK, name)
        if not os.path.exists(path):
            return self.send(b"", code=404)
        with open(path, "rb") as f:
            data = f.read()
        start = 0
        requested = self.headers.get("Range")
        if requested and requested.startswith("bytes="):
            start = int(requested[6:].split("-")[0] or 0)
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{len(data) - 1}/{len(data)}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(len(data) - start))
        self.end_headers()
        self.wfile.write(data[start:])

    def stream(self, kind, last):
        """One connection at a time: a second stream is refused."""
        global active
        number, extension = last.split(".")
        with lock:
            if active >= 1:
                return self.send(b"", code=403)
            active += 1
        try:
            if kind == "live" and number == "9":
                self.send(b"", code=404)
            elif kind == "live" and extension == "ts":
                self.live("mp2.ts" if number == "2" else "aac.ts")
            elif extension == "m3u8":
                with open(os.path.join(WORK, "hls.m3u8"), "rb") as f:
                    text = f.read().decode().replace("\nhls", f"\n{base_of(self)}/hls")
                self.send(text.encode(), "application/vnd.apple.mpegurl")
            else:
                self.file("movie.mkv" if extension == "mkv" else "movie.mp4", "video/mp4")
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            with lock:
                active -= 1

    def live(self, name):
        """A file sent at about the speed of playback, after a head start of 8 seconds."""
        with open(os.path.join(WORK, name), "rb") as f:
            data = f.read()
        per_second = len(data) // 60
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        self.connection.settimeout(60)
        self.wfile.write(data[: per_second * 8])
        for i in range(per_second * 8, len(data), per_second // 4):
            self.wfile.write(data[i : i + per_second // 4])
            time.sleep(0.25)


def base_of(handler):
    return f"http://{handler.headers['Host']}"


def api(q, base):
    action = q.get("action")
    if action is None:
        return {"user_info": {"auth": 1, "status": "Active", "max_connections": "1", "active_cons": str(active),
                              "allowed_output_formats": ["m3u8", "ts"]}, "server_info": {"timezone": "Europe/Berlin"}}
    if action.endswith("_categories"):
        return [{"category_id": str(i), "category_name": f"Group {i}"} for i in (1, 2)]
    logo = f"{base}/logo/a.png"
    if action == "get_live_streams":
        rows = [{"stream_id": i, "name": f"DE - Sample Channel {i} HD", "category_id": str(1 + i % 2),
                 "epg_channel_id": f"sample{i}.de", "stream_icon": logo} for i in range(1, 41)]
    elif action == "get_vod_streams":
        words = ["River", "Mountain", "Silver", "Winter", "Harbor", "Lantern", "Forest", "Signal"]
        rows = [{"stream_id": 100 + i, "name": f"EN - The {words[i % 8]} {words[(i // 8) % 8]} ({1990 + i % 30})",
                 "category_id": str(1 + i % 2), "tmdb": str(1000 + i), "stream_icon": logo,
                 "container_extension": "mkv" if i % 3 == 0 else "mp4"} for i in range(64)]
    elif action == "get_series":
        rows = [{"series_id": 500 + i, "name": f"Sample Series {i}", "category_id": "1", "cover": logo} for i in range(10)]
    elif action == "get_series_info":
        return {"episodes": {"1": [{"id": "900", "container_extension": "mp4"}]}}
    else:
        return {"info": {}}
    category = q.get("category_id")
    return [r for r in rows if category is None or r["category_id"] == category]


def guide():
    now = datetime.datetime.now(datetime.timezone.utc).replace(minute=0, second=0, microsecond=0)
    stamp = lambda t: t.strftime("%Y%m%d%H%M%S +0000")
    out = ['<?xml version="1.0" encoding="UTF-8"?><tv>']
    out += [f'<channel id="sample{i}.de"><display-name>Sample {i}</display-name></channel>' for i in range(1, 31)]
    for i in range(1, 31):
        for h in range(-2, 48):
            start = now + datetime.timedelta(hours=h)
            out.append(f'<programme channel="sample{i}.de" start="{stamp(start)}" stop="{stamp(start + datetime.timedelta(hours=1))}">'
                       f"<title>Show {h % 7}</title><desc>An invented program.</desc></programme>")
    return "".join(out) + "</tv>"


if __name__ == "__main__":
    media()
    print("ready", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
