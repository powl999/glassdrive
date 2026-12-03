# M0 result: phone-side AAP against the Carlinkit dongle works

Tested 2026-12-03 with the dongle on the PC (`scripts/carlink_host.py`) and the phone running
GlassDrive with Google Android Auto disabled (`scripts/phone-setup.sh`).

Sequence that works:

1. Phone opens RFCOMM to the dongle (UUID `4de17a00-52cb-11e6-bdf4-0800200c9a66`, phone is the client).
2. Dongle sends VersionRequest (id 4); phone answers VersionResponse (id 5).
3. Dongle stays silent; phone sends InfoRequest (id 2); dongle answers ssid/key/bssid (id 3).
   If the dongle sends a StartRequest (id 1), answer it immediately with StartResponse (id 7), like Gearhead does.
4. Phone joins the Wi-Fi with `WifiNetworkSpecifier`. Android shows a device chooser once;
   `scripts/wifi-approve.sh` taps it during tests, afterwards Android remembers it.
5. TCP to `192.168.43.1:54321`, StartResponse + ConnectStatus over RFCOMM.
6. AAP: HU version request 1.1, TLS 1.2 (phone = server, self-signed cert accepted),
   AUTH_COMPLETE, ServiceDiscoveryRequest → ServiceDiscoveryResponse (318 bytes, audio/mic/sensor/
   input/video channels).

The HU certificate is "JVC Kenwood" issued by "Google Automotive Link": the dongle presents a genuine
HU cert but does not verify the phone's certificate, so no Google key is needed on the phone side.

Gotchas: the dongle reboots without a USB host and its AP disappears on weak USB power (use a rear port).
Joining the dongle's Wi-Fi drops wireless adb, use USB adb during tests.
