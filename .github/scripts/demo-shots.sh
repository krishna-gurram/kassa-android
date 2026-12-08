#!/usr/bin/env bash
# Screenshots of the real screens with the demo household, from the debug build: folded, unfolded, dark.
# They land in ci-output/ (the ci-<run> release) so a change can be checked by eye before it ships.
set -u
DPKG=app.kassa.money.debug
ACT=$DPKG/app.kassa.money.ui.MainActivity
mkdir -p ci-output
./gradlew --no-daemon :app:installDebug > ci-output/demo-install.log 2>&1 || { tail -20 ci-output/demo-install.log; exit 1; }
# Drags up from 3/4 to 1/4 of the screen's height, whatever size the emulator is.
scroll() {
  local wh w h
  wh=$(adb shell wm size | tail -1 | grep -o '[0-9]*x[0-9]*'); w=${wh%x*}; h=${wh#*x}
  adb shell input swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 4)) 800
}
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "ci-output/demo-$1.png"; }
# Taps the first clickable element whose text or description (or a child's) is exactly $1.
# tap_prefix taps the first whose text starts with $1; tap_all taps every on-screen match of $1.
find_xy() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml ci-output/ui.xml > /dev/null 2>&1
  python3 - "$1" "$2" <<'PY'
import re, sys, xml.etree.ElementTree as ET
want, mode = sys.argv[1], sys.argv[2]
try:
    root = ET.parse('ci-output/ui.xml').getroot()
except Exception:
    sys.exit(0)
parent = {c: p for p in root.iter() for c in p}
hits = []
for n in root.iter('node'):
    vals = [v for v in (n.get('text'), n.get('content-desc')) if v]
    ok = any(v.startswith(want) for v in vals) if mode == 'prefix' else want in vals
    if not ok: continue
    m = n
    while m is not None and m.get('clickable') != 'true': m = parent.get(m)
    t = m if m is not None else n
    a, b, c, d = map(int, re.findall(r'\d+', t.get('bounds')))
    if c > a and d > b and (a + c) // 2 >= 0 and (b + d) // 2 >= 0: hits.append(((a + c) // 2, (b + d) // 2, m is not None))
hits.sort(key=lambda h: not h[2])
for x, y, _ in (hits if mode == 'all' else hits[:1]):
    print(x, y)
PY
}
tap_mode() {
  local found=0
  while read -r x y; do [ -n "$x" ] && { adb shell input tap "$x" "$y" < /dev/null; found=1; sleep 0.4; }; done < <(find_xy "$1" "$2")
  [ $found = 1 ] || echo "No \"$1\" on screen"
}
tap() { tap_mode "$1" exact; }
tap_prefix() { tap_mode "$1" prefix; }
tap_all() { tap_mode "$1" all; }

# Cashew import, end to end on a fresh install: a made-up Cashew backup is opened on the first-run Import page
# (debug builds take it from an intent extra instead of the system file picker), every question answered, imported.
FIX=cashew-fixture.sql
python3 .github/scripts/make-cashew-fixture.py /tmp/$FIX > ci-output/cashew-fixture.txt 2>&1
adb push /tmp/$FIX /data/local/tmp/$FIX > /dev/null 2>&1
adb shell "run-as $DPKG mkdir -p files" ; adb shell "run-as $DPKG cp /data/local/tmp/$FIX files/$FIX"
adb shell am start -W -n $ACT --es importFile $FIX > /dev/null 2>&1
shot cashew-1-found 10
tap "Next"; shot cashew-2-accounts
tap_all "Checking"; scroll; tap_all "Checking"; shot cashew-3-accounts-picked
tap "Next"; shot cashew-4-loans
tap_all "A person"; tap "A loan account"; scroll; shot cashew-5-loans-picked
tap "Next"; shot cashew-6-currency
tap "Next"; shot cashew-7-review 4
scroll; shot cashew-8-review-more
scroll; scroll; shot cashew-9-review-end
tap_prefix "Import "; shot cashew-10-done 6
tap "Open Kassa"; shot cashew-11-overview 5
tap "Accounts"; shot cashew-12-accounts
adb logcat -d | grep -A 30 "FATAL EXCEPTION" | grep -A 30 "$DPKG" > ci-output/cashew-crash.txt || true
adb shell am force-stop $DPKG
adb shell pm clear $DPKG > /dev/null 2>&1

adb shell am start -W -n $ACT --ez demo true > /dev/null 2>&1
shot 01-overview 14
scroll
shot 02-overview-scrolled
tap "Accounts"; shot 03-accounts
tap "Overview"
# The Fold's cover screen at the density its screenshots show (about 360 dpi, under 600dp wide so it keeps the bottom bar): Overview should fit.
adb shell wm size 1248x1972; adb shell wm density 360
shot 03b-cover 6
scroll; shot 03c-cover-after-swipe
# Most people have closed the tips: with them gone, Overview should fit with no scrolling.
adb shell input swipe 600 400 600 1600 400; sleep 1
tap "Close tips"; shot 03d-cover-no-tips
scroll; shot 03e-cover-no-tips-after-swipe
adb shell wm size reset; adb shell wm density reset
sleep 3
# The Fold's inner screen.
adb shell wm size 1812x2176; adb shell wm density 360
shot 04-unfolded 6
tap "Where it went"; shot 05-unfolded-page
adb shell input keyevent KEYCODE_BACK
sleep 2; scroll; shot 04b-unfolded-scrolled
tap "Accounts"; shot 06-unfolded-accounts
# Hide balances on the unfolded Accounts tab. Best effort: a tap that finds nothing only prints a line.
tap "Hide balances"; shot 06b-unfolded-accounts-hidden 2
tap "Show balances"
tap "Overview"
adb shell wm size reset; adb shell wm density reset
# Accounts on the cover screen (one column), then with balances hidden, then Overview still hidden, then back to shown.
adb shell wm size 1248x1972; adb shell wm density 360
sleep 3
tap "Accounts"; shot 06c-cover-accounts 4
tap "Hide balances"; shot 06d-cover-accounts-hidden 3
tap "Overview"; shot 06e-cover-overview-hidden 3
tap "Show balances"
adb shell wm size reset; adb shell wm density reset
sleep 3
adb shell cmd uimode night yes
shot 07-dark 5
adb shell settings put system font_scale 1.6; shot 07b-large-font 5; adb shell settings put system font_scale 1.0; sleep 3
tap "Settings"; sleep 2; tap "Expense categories"; sleep 2; tap "Dining"; sleep 2; scroll; shot 08-category-colors

# A card's "Where it went" page and the pad's calculator, best effort like the loan flow below: a step that finds nothing says so.
adb shell am force-stop $DPKG
adb shell am start -W -n $ACT > /dev/null 2>&1; sleep 6
tap "Accounts"; sleep 1
# The card group sits under Cash and bank: scroll until the card is on screen.
for _ in 1 2 3; do [ -n "$(find_xy "Travel card" exact)" ] && break; scroll; sleep 1; done
tap "Travel card"; sleep 2
tap "Where it went"; shot card-spending-1-statement 3
scroll; shot card-spending-2-more 1
scroll; shot card-spending-3-end 1
adb shell input keyevent KEYCODE_BACK; sleep 2
# A category (its tile, else its row) opens its own page; back returns to the same place.
tap "Where it went"; sleep 2
for _ in 1 2 3; do [ -n "$(find_xy "Groceries" exact)" ] && break; scroll; sleep 1; done
tap "Groceries"; shot card-spending-5-category 2
scroll; shot card-spending-5b-category-more 1
adb shell input keyevent KEYCODE_BACK; shot card-spending-6-back 2
adb shell input keyevent KEYCODE_BACK; sleep 2
tap "Where it went"; sleep 2; tap "6 months"; shot card-spending-4-six-months 2
scroll; shot card-spending-4b-six-months-more 1
adb shell input keyevent KEYCODE_BACK; sleep 2
tap "Add an entry"; sleep 2; shot calc-1-pad 1
tap "Calculator"; sleep 1
for k in 1 2 0 Plus 1 5 Percent; do tap "$k"; done
shot calc-2-sheet 1
tap_prefix "Use "; shot calc-3-used 2
adb shell input keyevent KEYCODE_BACK; sleep 1; tap "Discard"
adb logcat -d | grep -A 30 "FATAL EXCEPTION" | grep -A 30 "$DPKG" > ci-output/card-spending-crash.txt || true

# The loan flow, best effort: add a loan, record a payment, the loan page, change terms, correct the balance. Each step
# only looks for text on screen and taps it, and a step that can't find its element says so and the walk goes on, so a
# layout change costs a screenshot and never the build. Typing goes into a field by tapping its label first.
type_into() { tap "$1"; adb shell input text "$2" < /dev/null; sleep 0.6; }
adb shell am force-stop $DPKG
adb shell am start -W -n $ACT > /dev/null 2>&1; sleep 6
tap "Accounts"; sleep 1
tap "Add an account"; sleep 1
tap "Loan or mortgage"; sleep 1
type_into "Name" "Car%sloan"
type_into "Amount borrowed" "30000"
type_into "Interest rate a year" "6"
type_into "Term in months" "60"
adb shell input keyevent KEYCODE_BACK
shot loan-1-add 2
scroll; shot loan-1b-add-more 1
tap "Add loan"; shot loan-2-added 3
tap "Car loan"; shot loan-3-page 3
tap "Record a payment"; sleep 1
# The From field opens the account picker (a tile per account); a pick returns to the form.
tap "From, Choose"; sleep 1; tap "Everyday checking"; sleep 1; shot loan-4-payment 2
scroll; tap "Record payment"; sleep 2
shot loan-5-page-after-payment 2
scroll; shot loan-6-schedule 1
tap "Show full schedule"; shot loan-6b-full-schedule 1
scroll; scroll; shot loan-7-terms 1
tap "Change terms"; sleep 1
type_into "New interest rate a year" "7.25"
adb shell input keyevent KEYCODE_BACK
shot loan-8-change-terms 2
scroll; tap "Save change"; shot loan-9-saved 3
scroll; scroll; scroll; shot loan-10-history 1
tap "Correct balance"; sleep 1
type_into "Balance your lender shows" "21000"
shot loan-11-correction 2
tap "Save correction"; shot loan-12-corrected 3
adb logcat -d | grep -A 30 "FATAL EXCEPTION" | grep -A 30 "$DPKG" > ci-output/loan-crash.txt || true
adb shell am force-stop $DPKG

adb shell cmd uimode night no
adb shell am force-stop $DPKG
rm -f ci-output/ui.xml
