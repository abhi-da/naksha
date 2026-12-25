# Helping

## Help the map, no code needed

Open **Contribute** in the app. Add the shops, villages, tolas, hand pumps and paths you know. Everything goes to OpenStreetMap, so
every app that uses it gets better, not only this one.

- Add only what you know or have seen yourself.
- Never copy from Google Maps or another map. OpenStreetMap has to delete such data.
- Look first whether the place is there already.

## Report a fault

Open an issue. Say what you did, what you expected and what happened, and which phone you have. After a crash, Settings has
"Share the last crash report". Read it before you post it, and leave out places you do not want to make public.

## Change the code

1. Build with Android Studio, or `gradle assembleRelease` with JDK 17. Without a signing key the APK comes out unsigned.
2. Keep it light: plain Android views, no new library unless there is no other way.
3. Words on the screen are plain English, short, and without jargon.
4. New servers must allow use by a public app. Write down their terms in the pull request.

Good first jobs: Hindi and other Indian languages, more kinds of places in `core/Sorts.kt`, auto and taxi fares of your city in
`core/Fares.kt` (with a link to the official rate), and testing on phones we do not have.

The logic tests in `tests` still use fixed folders of the machine they were written on. Making them run anywhere is a welcome change too.
