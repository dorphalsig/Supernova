# Fake provider

An invented XC provider for tests. All names, logins and pictures are made up.

## Run it on a computer

    ./gradlew :fakeprovider:run
    ./gradlew :fakeprovider:run --args="port=9000 fault=511&on=stream"

In the Android emulator type the server `http://10.0.2.2:8899`, username `testuser`, password `testpass`.
An emulator without KVM needs `-qemu -cpu max`: without it, Android's video decoder crashes (SIGILL)
on every stream. Gradle needs `ANDROID_HOME` for this, as for every task of this repository.

## Switch faults on while it runs

Open these addresses on the computer, or call them with `curl`. Quote them in a shell.

| Address | Effect |
| --- | --- |
| `/fake` | Shows what is switched on |
| `/fake?reset` | A good fake again |
| `/fake?fault=511&on=stream` | Code 511 for streams. Any HTTP code works |
| `/fake?fault=silence&on=live,movies` | The two lists get no answer |
| `/fake?fault=breakoff&on=stream&id=3&times=2` | The next 2 streams of channel 3 break off |
| `/fake?otherDevices=1` | Another device uses the only connection |
| `/fake?password=newpass` | Only this password is accepted from now on. `username` works the same way |
| `/fake?login.status=Expired` | A field of `user_info`. The value `missing` leaves it out |

- **Faults:** an HTTP code, `silence`, `stall` (silent in the middle), `breakoff` (closed in the middle),
  `truncated` (complete transfer of half the document; a live stream ends after 10 s, a movie after half of it), `html`, `otherjson`,
  `emptyobject`, `userinfo`, `redirect` (or `redirect:<address>`), `slow:<milliseconds>` (the answer is sent slowly; streams are not slowed).
- **`on`:** `login`, `categories`, `live`, `movies`, `series`, `short_guide`, `guide`, `stream`, `picture`,
  `details`.
  Without `on`, everything but pictures.
- **Limit:** a running MPEG-TS stream or movie uses one connection, an HLS stream none. A stream above the limit is
  refused with code 403. With `catalogCounts`, category, list and
  guide requests use connections too: they count in `active_cons` and are refused above the limit. The login
  check is always answered.
- **Other names:** `maxConnections`, `refusalCode`, `catalogCounts`, `brokenEntries`, `gzipGuide`.

A redirect goes to a second port under another host name. For the emulator this is the computer's address
in the home network; `otherHost=<name>` sets another one.

## In a test

    FakeProvider().use { provider ->
        provider.fail(Fault.Status(511), Endpoint.STREAM)
        // provider.address, FakeProvider.USER, FakeProvider.PASSWORD
    }

A test changes the accepted login with `provider.username` and `provider.password`. `reset()` sets the old one again.

Tests also get `refusedAddress`, `unknownNameAddress` and `untrustedAddress` (TLS error).

## Movie details

`get_vod_info` answers for the movies 1000 to 1015. Most have every field. These differ:

| Movie | Title | Details |
| --- | --- | --- |
| 1015 | The Signal Mountain (2005) | Every field, with a long plot |
| 1013 | The Lantern Signal (2003) | No plot |
| 1011 | The Winter Lantern (2001) | `info` is an empty list |
| 1009 | The Mountain Winter (1999) | No cast |
| 1007 | The Signal River (1997) | No `duration`, and `duration_secs` in minutes |
| 1005 | The Lantern Forest (1995) | Plot and rating of a wrong type |

All six are in the category "Films EN".

## Streams

Channels 1 to 40 play as MPEG-TS and HLS without end: a generated picture with two audio tracks
(German, English). Channel 40 is radio. `make-media.sh` makes the files again.

Every movie plays the same MP4 file of 10 minutes, whatever its extension: `/movie/testuser/testpass/1000.mp4`.
It has two audio tracks and two subtitle tracks (German, English).
It takes `Range: bytes=<first>-`, and a running request uses one connection, as for a channel. The faults
`stall`, `breakoff` and `truncated` do not change it yet. Episodes have no streams yet.
