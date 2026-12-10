#!/bin/bash
# usage: measure.sh <apk> <label>
A=~/Library/Android/sdk/platform-tools/adb; P=app.sakin.launcher
$A install -r "$1" >/dev/null && $A shell cmd package compile -m speed-profile -f $P >/dev/null
$A shell input keyevent HOME; sleep 2; $A shell am force-stop $P; $A logcat -c; $A logcat -b crash -c
$A shell input keyevent HOME; sleep 15
echo "== $2"
$A logcat -d | grep -E "Displayed $P|Fully drawn $P" | sed 's/.*Displayed/Displayed/' | head -2
$A logcat -d -s SakinPerf | grep load | sed 's/.*SakinPerf: //' | head -2
$A logcat -c; $A shell input keyevent HOME; sleep 2; $A shell input keyevent HOME; sleep 3
echo "reloads after 2 Home presses: $($A logcat -d -s SakinPerf | grep -c load)"
$A shell dumpsys gfxinfo $P reset >/dev/null
for i in 1 2 3 4; do $A shell input swipe 150 1200 950 1200 250; sleep 1.2; $A shell input swipe 540 1900 540 500 250; sleep 1.2; $A shell input swipe 950 1200 150 1200 250; sleep 1.2; $A shell input swipe 540 1900 540 500 200; sleep 1.2; $A shell input keyevent BACK; sleep 1; done
$A shell dumpsys gfxinfo $P | grep -E "Total frames|^Janky frames:|50th|90th|95th|99th"
$A shell dumpsys meminfo $P | grep -E "TOTAL PSS"
echo "crashes: $($A logcat -d -b crash | grep -c $P)"
