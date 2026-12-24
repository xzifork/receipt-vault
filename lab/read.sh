#!/bin/bash
# read.sh PHOTOS OUT: starts an emulator, reads every photo in the app, saves the words.
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
A="$ANDROID_HOME/platform-tools/adb"; PK=com.receiptvault.app.debug; D=/sdcard/Android/data/$PK/files/ocr
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd -n t -k "system-images;android-30;aosp_atd;x86_64" > /dev/null
printf 'disk.dataPartition.size=6G\n' >> "$ANDROID_AVD_HOME"/t.avd/config.ini || true
"$ANDROID_HOME/emulator/emulator" -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 > emulator.log 2>&1 &
timeout 300 "$A" wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done; sleep 15' || { tail -40 emulator.log; exit 1; }
"$A" root; sleep 3; "$A" wait-for-device
for i in 1 2 3 4 5; do "$A" install -r -g app/build/outputs/apk/noGooglePlay/debug/app-noGooglePlay-debug.apk && break; sleep 10; done
"$A" shell pm path $PK > /dev/null || exit 1
"$A" push "$1" /data/local/tmp/ocr > /dev/null
"$A" shell "mkdir -p $D; cp /data/local/tmp/ocr/* $D/; rm -rf /data/local/tmp/ocr; chmod 666 $D/*; chmod 777 $D"
go() { "$A" shell am start -n $PK/com.receiptvault.app.OcrActivity; }
go
last=-1
for i in $(seq 400); do
  sleep 15
  "$A" shell ls $D/DONE > /dev/null 2>&1 && break
  c=$("$A" shell "ls $D | grep -c words" | tr -d '\r'); echo "$(date +%T) $c"
  # A crash on one photo: leave it out and go on.
  if [ -z "$("$A" shell pidof $PK)" ]; then echo "stopped at $c"; [ "$c" = "$last" ] && break; last=$c; go; fi
done
"$A" shell "rm -f $D/*.jpg $D/*.jpeg $D/*.png $D/*.webp"
mkdir -p "$2"; "$A" pull $D/. "$2" > /dev/null; ls "$2" | grep -c words
