# bash run.sh <serial> <giọng...>: cài, nạp giọng thử, chụp trứng nghe / nứt / nở / sống
export MSYS_NO_PATHCONV=1
A="/c/AndroidStudio/sdk/platform-tools/adb.exe -s $1"; shift
P=com.sorenstudio.voicecreature; D=/sdcard/Android/data/$P/files
$A install -r -g ../app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
$A shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; am start -n $P/.MainActivity" >/dev/null; sleep 2
$A push voices /data/local/tmp/vc >/dev/null 2>&1; $A shell "run-as $P mkdir -p files; for f in /data/local/tmp/vc/voices/*.wav /data/local/tmp/vc/*.wav; do [ -f \$f ] && cat \$f | run-as $P sh -c \"cat > files/\$(basename \$f)\"; done; rm -r /data/local/tmp/vc"; $A logcat -c
mkdir -p shots
for v in "$@"; do
 $A shell "am force-stop $P; am start -n $P/.MainActivity --es wav $v.wav" >/dev/null
 sleep 2.6; $A exec-out screencap -p > shots/${v}_1.png
 sleep 1.2; $A exec-out screencap -p > shots/${v}_2.png
 $A exec-out screencap -p > shots/${v}_3.png
 sleep 4; $A exec-out screencap -p > shots/${v}_4.png
done
$A logcat -d -s Dna:D Stage:D AndroidRuntime:E | grep -v "^---" | cut -c20-
