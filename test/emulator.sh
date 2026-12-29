#!/bin/sh
# What droidhand must not do, on an emulator with the example app. Needs an image that has su
# (google_apis). It touches the screen, locks it and posts a notification, so not for a real phone.
set -u
cd "$(dirname "$0")/.."
hand=${DROIDHAND:-target/release/droidhand}
total=0 failed=0
root() { adb shell -n "su 0 sh -c '$1'"; }
call() { "$hand" call --op "$1" </dev/null 2>&1; }
batch() { call "{\"method\":\"batch\",\"observe\":true$told${2:-},\"steps\":[$1]}"; }
says() { # name, answer, pattern, or ! and a pattern that must not be there
  total=$((total + 1))
  if [ "$3" = "!" ]; then printf %s "$2" | grep -qE -- "$4" && ok=1 || ok=0; else printf %s "$2" | grep -qE -- "$3" && ok=0 || ok=1; fi
  if [ $ok = 0 ]; then echo "  ok     $1"; else failed=$((failed + 1)); echo "  FAILED $1"; printf '%s\n' "$2" | cut -c1-6000; fi
}
# A phone that runs in a container has no touch panel, so droidhand has to be told each time.
panel=$(adb shell -n getevent -pl | awk '/^add device/ { d = $NF } /ABS_MT_POSITION_X/ { print d; exit }')
[ -n "$panel" ] && told= || told=',"nobody_is_there":true'
app='{"step":"launch","path":"Packing list"}'
pause='{"step":"wait","condition":{"kind":"pause"},"timeout_ms":5000}'
add() { echo "{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"New item\"},\"kind\":{\"action\":\"set_value\",\"value\":\"$1\"}},{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"Add\"},\"kind\":{\"action\":\"invoke\"}}"; }

trial() { echo "{\"step\":\"launch\",\"path\":\"Trials\"},{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"$1\"},\"kind\":{\"action\":\"invoke\"}}"; }
press() { echo "{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"$1\"${2:-}},\"kind\":{\"action\":\"invoke\"}}"; }
scroll() { echo "{\"step\":\"act\",\"kind\":{\"action\":\"scroll\",$1}}"; }
wait_for() { echo "{\"step\":\"wait\",\"condition\":{\"kind\":\"text_present\",$1},\"timeout_ms\":${2:-10000}}"; }

mkdir -p out
adb uninstall example.packinglist >/dev/null 2>&1; adb uninstall example.trials >/dev/null 2>&1
adb install -r examples/packing-list/packing-list.apk >/dev/null
adb install -r test/app/trials.apk >/dev/null
echo "Android $(adb shell -n getprop ro.build.version.release), API $(adb shell -n getprop ro.build.version.sdk)"
says "an ordinary batch" "$(batch "$app,$(add Stove)")" '"compact_text":".*Stove'

echo "# a caller that goes away"
"$hand" call --op "{\"method\":\"batch\"$told,\"steps\":[$pause,$(add Ghost)]}" </dev/null >/dev/null 2>&1 &
sleep 2; kill $!; sleep 5
says "its later steps are not done" "$(call '{"method":"observe"}')" ! Ghost

echo "# the owner's finger"
if [ -z "$panel" ]; then
  told=
  says "no panel: no batch that acts" "$(batch "$app,$(add Lamp)")" touches_not_watched
  told=',"nobody_is_there":true'
else
batch "$pause,$(add Rope)" >out/touched.json &
sleep 2; root "sendevent $panel 3 47 0; sendevent $panel 3 57 1; sendevent $panel 3 53 200; sendevent $panel 3 54 9000; sendevent $panel 0 0 0; sendevent $panel 3 57 4294967295; sendevent $panel 0 0 0"; wait $!
says "a touch ends the batch" "$(cat out/touched.json)" human_interrupted
says "and nothing was added" "$(cat out/touched.json)" ! Rope
root "chmod 000 /dev/input/event*"; "$hand" restart
says "touches that go unnoticed: no batch that acts" "$(batch "$app,$(add Lamp)")" touches_not_watched
says "reading still works and says so" "$(call '{"method":"observe"}')" '"touches":"not watched'
says "unless nobody is there" "$(batch "$app,$(add Lamp)" ',"nobody_is_there":true')" '"compact_text":".*Lamp'
root "chmod 660 /dev/input/event*"; "$hand" restart
fi

echo "# what is left out"
says "a code" "$(batch "$app,$(add 'Your code: 482193')")" 'code left out'
says "a code that is asked for" "$(call '{"method":"observe","private":true}')" 482193
says "a code is not carried on by accident" "$(batch '{"step":"read","text":"Your code","as":"x"}')" left_out
adb shell -n "cmd notification post -S messaging --conversation Asha --message 'Asha:Rent is due' chat Rent" >/dev/null
shade='{"step":"launch","path":"notifications"}'
said=$(batch "$shade")
says "a notification is there" "$said" 'content left out'
says "its words are not" "$said" ! 'Rent is due'
# The shade can redraw a row between the filtered and private readings.
said=$(batch "$(wait_for '"text":"Rent is due"' 4000)" ',"private":true')
says "its words when they are asked for" "$said" '^."id":1,"ok":true.*"compact_text":.*Rent is due'
batch '{"step":"act","kind":{"action":"hotkey","keys":["back"]}}' >/dev/null

echo "# the names in Settings, on a page that is still filling"
for try in 1 2 3; do
  adb shell -n am force-stop com.android.settings
  said=$(batch '{"step":"launch","path":"Settings"},{"step":"act","target":{"by":"locator","name":"Battery"},"kind":{"action":"invoke"}},{"step":"read","text":"%"}')
  says "a row below the screen, $try" "$said" '^."id":1,"ok":true'
  call '{"method":"tree"}' >"out/settings-$try.json"
done
says "typed as it was given" "$(batch "$app,{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"New item\"},\"kind\":{\"action\":\"type_text\",\"text\":\"Stove 22\"}}")" 'New item.* = ..Stove 22..'
said=$(batch "$(trial 'Long list'),$(press Nonsuch)")
says "a search that scrolled has sent something" "$said" '"code":"not_found".*"sent":true'

settings='{"step":"launch","path":"android.settings.SETTINGS"}'
# Android 14 keeps this page in the app that also asks for permissions. Others word and place it differently, so there it is opened by its address.
if [ "$(adb shell -n getprop ro.build.version.sdk)" = 34 ]; then
  said=$(batch "$settings,$(press 'Security & privacy'),$(press 'More security & privacy')")
  says "Security & privacy is a page and no question" "$said" '"title":"More security'
else
  says "the security page is a page and no question" "$(batch '{"step":"launch","path":"android.settings.SECURITY_SETTINGS"}')" '^."id":1,"ok":true'
fi
says "a page opened by its name is not left to look for a row further down" "$(batch "{\"step\":\"launch\",\"path\":\"android.settings.SOUND_SETTINGS\"},$(press 'Dial pad tones'),$(press 'Dial pad tones')")" '"package":"com.android.settings"'
says "a request without steps shows the screen" "$(call "{\"method\":\"batch\"$told,\"observe\":true}")" '"ok":true.*"compact_text"'
says "a web address that begins like a package" "$(batch '{"step":"launch","path":"android.example.com"}')" ! 'no app with the package'
says "a web address does not open an app that has its words" "$(batch '{"step":"launch","path":"trials.example"}')" ! '"package":"example.trials"'
says "a package that has no page is no web address" "$(batch '{"step":"launch","path":"com.android.permissioncontroller"}')" '"code":"not_found".*"sent":false'

echo "# steps that fail"
says "a failed step fails the batch" "$(batch "$app,$(press Nonsuch),$(press Add)")" '^."id":1,"ok":false.*"completed":false.*"failed_step":2'
"$hand" call --op "{\"method\":\"batch\"$told,\"steps\":[$app,$(press Nonsuch)]}" </dev/null >out/failed.json; says "with exit code 1, and shows the screen unasked" "$? $(cat out/failed.json)" '^1 .*"compact_text"'
says "as text" "$("$hand" call --text --op "{\"method\":\"batch\"$told,\"steps\":[$app,$(press Nonsuch)]}" </dev/null)" 'FAILED not_found: no control is named "Nonsuch"'
said=$(batch "$(press Nonsuch),$app" ',"keep_going":true')
says "a later success does not hide the failure or the launch" "$? $said" '^1 .*"ok":false.*"step":1.*"completed":false.*"sent":true.*"failed_step":1'

echo "# scrolling"
says "down" "$(batch "$(trial 'Long list'),$(scroll '"direction":"down"')")" '"moved":true'
says "and up" "$(batch "$(scroll '"direction":"up"')")" '"moved":true.*Row 1.\\"'
says "at the beginning nothing moves" "$(batch "$(scroll '"direction":"up","amount":3'),$(scroll '"direction":"up"')")" '"moved":false'
says "to a text" "$(batch "$(scroll '"until":"Row 48"')")" '"compact_text":".*Row 48'

echo "# waiting"
says "a text behind another page is not there" "$(batch "$(trial Search),$(wait_for '"text":"Rice Bowl"')")" '"code":"settled"'
says "until ignores text behind another page" "$(batch "$(scroll '"until":"Rice Bowl"')")" '"code":"not_found"'
says "one of two outcomes" "$(batch "$(trial Order),$(press 'Go to the cart'),$(wait_for '"any":["Savings","no longer available"]')")" '"matched":"no longer available"'
says "only what is new" "$(batch "$(press 'Go to the cart'),$(wait_for '"text":"no longer available","new":true')")" '"code":"settled"'

echo "# pressing"
says "in one of several rows" "$(batch "$(trial Shop),$(press ADD ',"within":"4pcs Churros"')")" 'In the cart: 4pcs Churros'
says "without the row it is refused" "$(batch "$(press ADD)")" ambiguous_target
said=$(batch "$(trial 'Drawn shop'),$(press ADD ',"within":"4pcs Churros"')")
if printf %s "$said" | grep -q no_word_search; then says "a button that is only drawn: refused, nothing pressed" "$said" 'The cart is empty'
else
says "a button that is only drawn" "$said" 'In the cart: 4pcs Churros'
says "a word that is not drawn" "$(batch "$(press SOLD ',"within":"4pcs Churros"')")" '"code":"not_found".*"sent":false'
fi
said=$(batch "$(trial 'Late bar'),{\"step\":\"wait\",\"condition\":{\"kind\":\"text_present\",\"text\":\"Pay\"}},$(press Coupon)")
says "a bar that came late: refused with its name" "$said" 'covered by Button ..Pay'
says "and nothing was pressed" "$said" 'Nothing was pressed'
says "what the caller has ruled out" "$(batch "$(press Pay)" ',"never":["Pay"]')" '"code":"ruled_out".*"sent":false'
enter='{"step":"act","kind":{"action":"hotkey","keys":["enter"]}}'
says "nor does Return press what has the focus" "$(batch "$enter" ',"never":["Pay"]')" '"code":"ruled_out"'
says "Return in a text field still works then" "$(batch "$app,{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"New item\"},\"kind\":{\"action\":\"type_text\",\"text\":\"Mug\"}},$enter" ',"never":["Pay"]')" '^."id":1,"ok":true'
said=$(batch "$(trial 'Deaf box'),$(press 'Wake me')")
says "a press that was not heard is told" "$said" '"code":"not_taken"'
says "and not repeated" "$said" 'Pressed 1 times'
says "the caller presses again" "$(batch "$(press 'Wake me')")" '^."id":1,"ok":true.*Pressed 2 times'

echo "# a long way down"
says "the last row of a list, right after the search for it" "$(batch "$(trial Files)")" 'compact_text.*File note_1.txt'
says "a page that comes late, after a long search" "$(batch "$(trial Files),$(press 'File note_80.txt 12/29/2026')")" 'compact_text.*This is note_80'
says "a row by the words it shows, past a file with a longer name" "$(batch "$(trial Files),$(press note_9.txt)")" 'compact_text.*This is note_9.txt'

said=$(batch "$(trial Chips),$(press Clothes),{\"step\":\"read\",\"text\":\"to pay back\"}")
says "a button in a row that goes on to the side" "$said" 'Chosen: Clothes'
says "the lines of a long text that have a word, also far down" "$said" '"read":"Text, 2 lines with it:.n  Entry 60.*Entry 120'
says "a cut text says so" "$said" 'more characters; read this control'

said=$(batch "$(trial Pager),$(press 'Nothing like it')")
says "a search does not turn the app's pages" "$said" '"code":"not_found".*First page'

says "a question that came up is told, also when nobody asked for the screen" "$(call "{\"method\":\"batch\"$told,\"steps\":[$(trial Asks),$(press 'Keep it')]}")" 'a dialog is open now: .*Disclaimer.*(Fine|FINE)'

says "also when the page had come to rest before the press" "$(call "{\"method\":\"batch\"$told,\"steps\":[$(trial Asks),$pause,$(press 'Keep it')]}")" 'a dialog is open now: .*Disclaimer'

says "a button that is enabled a moment later" "$(batch "$(trial Asks),$(press 'Wake it'),$(press 'Wakes late')")" 'compact_text.*Woken'
says "one that stays disabled is refused" "$(batch "$(trial Asks),$(press 'Wakes late')")" '"code":"disabled"'

echo "# rows that change after they were listed"
number() { call '{"method":"observe"}' | grep -oE "\[[^]]*\] Button [^ ]*$1" | sed -n "$2s/^.\([^]]*\)].*/\1/p"; }
by_number() { echo "{\"step\":\"act\",\"target\":{\"by\":\"token\",\"token\":\"$1\"},\"kind\":{\"action\":\"invoke\"}}"; }
batch "$(trial Cart)" >/dev/null
milk=$(number Remove 1) bread=$(number Remove 2)
said=$(batch "$(by_number "$milk"),$(by_number "$bread")")
says "a number does not follow its box to the next row" "$said" '"code":"stale_token"'
says "the first was removed, and nothing else" "$said" 'Nothing was removed; Milk.. '
says "the row can be named" "$(batch "$(press Remove ',"within":"Bread"')")" 'Nothing was removed; Milk; Bread.. '
said=$(batch "$(trial Gaps),$(press Stop)")
says "a part that is gone when it is asked for" "$said" '^."id":1,"ok":true.*It was stopped.*What is left'

echo "# the clipboard"
clip='"target":{"by":"locator","name":"clipboard"}'
said=$(batch "{\"step\":\"act\",$clip,\"kind\":{\"action\":\"set_value\",\"value\":\"mine\"}},$(trial 'Paste field'),{\"step\":\"act\",\"target\":{\"by\":\"locator\",\"name\":\"Greeting\"},\"kind\":{\"action\":\"type_text\",\"text\":\"Grüße 🙂\"}},{\"step\":\"read\",$clip}")
says "a field that only takes the clipboard" "$said" 'Greeting.* = ..Grüße 🙂'
says "and the clipboard is given back" "$said" '"read":"mine"'

echo "# one app only"
adb shell -n "cmd notification post -t Bank bank 'You paid 500'" >/dev/null
says "nothing of the others" "$(batch "$shade" ',"app":"Trials"')" ! 'left out|paid'
batch '{"step":"act","kind":{"action":"hotkey","keys":["back"]}}' >/dev/null
says "only what has changed" "$(call '{"method":"observe"}' >/dev/null; call '{"method":"observe","changes":true}')" '"only_changes":true'

echo "# questions and locks"
said=$(batch "$(trial Camera),$(press 'Take a picture'),$(wait_for '"text":"allow"' 20000)")
says "a question about a permission" "$said" permissioncontroller
says "is not answered with yes" "$(batch "$(press 'While using the app')")" permission_dialog
says "Enter cannot agree either" "$(batch '{"step":"act","kind":{"action":"hotkey","keys":["enter"]}}')" permission_dialog
says "it can be declined" "$(batch "$(press 'Don’t allow')")" 'It was declined'
adb shell -n locksettings set-pin 4711 >/dev/null; adb shell -n input keyevent SLEEP; sleep 7; adb shell -n input keyevent WAKEUP; sleep 1
says "a locked phone" "$(batch "$app,$(add Axe)")" '"code":"locked"'
adb shell -n input keyevent MENU; sleep 1; adb shell -n input text 4711; adb shell -n input keyevent ENTER; sleep 1
adb shell -n locksettings clear --old 4711 >/dev/null

echo "# one phone in two ways"
adb connect localhost:5555 >/dev/null; sleep 1; adb devices
says "is one phone" "$(call '{"method":"ping"}')" '"ok":true'
adb disconnect localhost:5555 >/dev/null

adb shell -n cat /data/local/tmp/droidhand.log | tail -40
echo "$((total - failed)) of $total passed"
[ $failed = 0 ]
