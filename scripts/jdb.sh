#!/bin/bash
# jdb from a script. Sets breakpoints, resumes the program, and at every stop runs the same commands and goes on.
#   scripts/jdb.sh [-p port] 'stop in pkg.Class.method' 'catch all java.lang.AssertionError' ...
# AT_STOP holds the commands for a stop, one per line. Default: where, locals.
# The program must already wait on the port (default 5005). The output of jdb is printed and kept in /tmp/jdb.log.
# An app does not end by itself, so jdb leaves it IDLE seconds (default 30) after the last stop.
set -euo pipefail
port=5005
if [ "${1:-}" = -p ]; then port=$2; shift 2; fi
[ $# -gt 0 ] || { sed -n '2,5p' "$0" >&2; exit 2; }
stops=${AT_STOP:-$'where\nlocals'}
idle=${IDLE:-30}
jdb=${JAVA_HOME:+$JAVA_HOME/bin/}jdb
log=/tmp/jdb.log
: > "$log"
in=$(mktemp -u)
mkfifo "$in"
trap 'rm -f "$in"' EXIT

# Gradle and Android need a while to open the port.
for _ in $(seq 1 600); do
    (exec 3<>"/dev/tcp/localhost/$port") 2>/dev/null && break
    sleep 1
done
# jdwp allows one connection at a time, so the probe above has to be gone before jdb connects.
sleep 1
stdbuf -oL "$jdb" -sourcepath "$(ls -d */src/*/kotlin | paste -sd:)" \
    -connect "com.sun.jdi.SocketAttach:hostname=localhost,port=$port" < "$in" > "$log" 2>&1 &
pid=$!
exec 4>"$in"
say() { echo "$1" >&4; sleep "${2:-1}"; }
sleep 3
for command in "$@"; do say "$command"; done
# A test JVM is suspended until "cont". An app runs already, and "cont" would run past its first stop.
if grep -q 'VM Started' "$log"; then say cont 0; fi
seen=0
quiet=0
while kill -0 $pid 2>/dev/null; do
    now=$(grep -c -E 'Breakpoint hit:|Exception occurred:|Step completed:' "$log" || true)
    if [ "$now" -gt "$seen" ]; then
        seen=$now
        sleep 1
        while read -r command; do say "$command" 2; done <<<"$stops"
        # A thrown exception is thrown again by every frame of the test runner, so only its first stop counts.
        if tail -n 80 "$log" | grep -q 'Exception occurred:'; then
            for command in "$@"; do
                [[ $command != catch\ * ]] || say "ignore ${command#catch }"
            done
        fi
        say cont 0
        quiet=0
    elif [ "$seen" -gt 0 ] && [ $((quiet += 1)) -ge "$idle" ]; then
        say exit
        break
    fi
    sleep 1
done
exec 4>&-
# Frames of the test runner are left out. The whole output stays in the log.
grep -v -E '^ +\[[0-9]+\] (jdk\.|java\.lang\.reflect|org\.junit|org\.gradle|org\.robolectric|worker\.)|JAVA_OPTIONS|JAVA_TOOL' "$log" || true
echo "== stops: $seen (all of the output: $log)"
