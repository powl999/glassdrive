# M8: phone audio in the car

- **Channels:** GlassDrive opens the head unit's audio sinks. Per sink it sends SETUP (PCM), receives CONFIG and sends START. The media sink (ch4) gets PCM at 48 kHz, stereo, 16 bit, in 20 ms chunks, and each chunk is acked. Chunks that don't fit the ack window are dropped, so audio never blocks the video.
- **Capture:** Audio comes from AudioPlaybackCapture (media, game and unknown usages) through a MediaProjection. Shizuku sets the `PROJECT_MEDIA` app op, so the capture consent is granted without a dialog. Every app that plays media is captured: Melo, Spotify, YouTube Music, and GlassDrive's own announcements.
- **Not captured:** Android lets normal apps capture only media sound. Navigation voice (Google Maps) and calls stay on the phone.
- **Phone speaker:** The capture is taken before the phone's volume is applied, so the phone speaker is muted while the car plays the sound. The old volume is saved and restored when the session ends, or when the app next starts after a crash.
- **Tested on the dongle bench:** a 440 Hz test tone arrives in the dongle's audio stream at the expected level (`--ez tone true` in `PreviewActivity`). It still arrives with the phone volume at 0.

## Desktop Head Unit (Android Auto simulator)

GlassDrive listens on `127.0.0.1:5277`. To connect the simulator:

    adb forward tcp:5277 tcp:5277
    LD_LIBRARY_PATH=libs ./desktop-head-unit --adb=5277

The DHU connects and finishes TLS, then refuses the session with "Invalid peer certificate name …
auth failure". The DHU requires a phone certificate signed by Google. The Carlinkit dongle does not
check this. The DHU would only work with the phone key from Google's Android Auto app.

## Spotify and other apps that refuse GlassDrive

Their Android Auto layouts (Car App Library service and media browser) accept only Google's
Android Auto, which they check by signature. Shizuku runs as the shell user and cannot pass for
Google's Android Auto. So GlassDrive shows the real app in landscape on a car display.
