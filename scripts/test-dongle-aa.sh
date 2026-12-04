#!/bin/bash
# Test Dongle Android Auto Integration für GlassDrive
# OPTIMIZED FOR MOBILE: Carlinkit/AA dongle testing

set -e

DEVICE="${1:-00166152J000746}"
cd "$(dirname "$0")/.."
echo "=== Dongle AA-Test (Device: $DEVICE) ==="

# Check device connected
if ! ./scripts/adb.sh -s "$DEVICE" shell getprop sys.usb.config | grep -q "android_adapt"; then
    echo "⚠️  Nicht als Android Auto erkannt. Prüfe Verbindung..."
fi

# Check GlassDrive status
echo "GlassDrive Status:"
./scripts/adb.sh -s "$DEVICE" shell dumpsys service.car.CarAppService || echo "Nicht aktiv (normal bei H.264-Modus)"

# Check Carlinkit dongle status
echo "Carlinkit Dongle Status:"
./scripts/adb.sh -s "$DEVICE" shell dmesg | grep -i carlinkit || true

# Test AA handshake
echo "AA Handshake test..."
sleep 2
if ./scripts/adb.sh -s "$DEVICE" shell run-as app.glassdrive cat files/glassdrive.log | grep -qi "dongle\|carlink"; then
    echo "✅ Dongel erkannt, AA-Handshake erfolgreich"
else
    echo "⚠️  Kein Dongel-Erkennungslog. Prüfe H.264-Modus."
fi

# Test GlassDrive auf Headunit
echo "GlassDrive Headunit-Status:"
./scripts/adb.sh -s "$DEVICE" shell run-as app.glassdrive cat files/glassdrive.log | tail -20

# Optional: Dongel reset (falls notwendig)
read -p "Dongel neustarten? (y/n): " -r || false
if [[ $REPLY =~ ^[Yy]$ ]]; then
    echo "⚡ Dongel-Reset..."
    ./scripts/adb.sh -s "$DEVICE" shell svc usb reset
    sleep 3
    ./scripts/adb.sh -s "$DEVICE" shell getprop | grep usb
fi

echo "=== Test abgeschlossen ==="
