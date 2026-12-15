# M3: speed cameras (Blitzer)

- Data: fixed speed cameras (`highway=speed_camera`) from OpenStreetMap, © OpenStreetMap contributors, ODbL.
  A Germany snapshot (5193 cameras, `app/src/main/assets/cameras_DE.json`) ships with the app so it
  works offline at once; the app refreshes the whole-country set from the Overpass API every 14 days
  (no position is sent). Outside Germany it fetches 0.25° tiles around the position (only tile
  corners leave the phone), cached 14 days, several Overpass mirrors, retry after 60 s.
- Warning: GPS (1 Hz) with heading; cameras ahead within ±35° of the heading, tagged camera direction
  must match. Early warning at max(400 m, 8 s·speed), close warning at max(150 m, 3 s·speed);
  banner (orange/red) + spoken warning, once per camera and stage.
- UI: Blitzer screen (distance ring, limit sign, speed, on/off), card in the split layout.
- Mobile speed traps are not in OSM; not covered.
- Test: `scripts/preview-shot.sh out.jpg --es screen CAMERAS --es gps 52.50979,13.4869023,50,0`
  (lat,lon,km/h,bearing; simulated fixes override the real GPS until the app restarts).
  Unit tests: `./gradlew :app:testDebugUnitTest`.
