# StudyDroid

Small native Android app for studying [StudyCraft](https://github.com/JeyKul/studycraft) decks on the go.
No AI, no server, fully offline: exercises are built from the cards themselves.

- Fill the gap, multiple choice, pick the right terms, put words in order, speak or type
- Same `.md` deck format and card ids as the Minecraft mod
- Material You colors, haptic feedback, spaced repetition (Leitner boxes)

## Install

Download the APK from the latest [Actions run](https://github.com/JeyKul/StudyDroid/actions) (artifact `StudyDroid-apk`),
signed with the same release key every time, so updates install over the old version;
open it on the phone and allow installing from that source.

## Decks

Import decks under **Decks → Import deck**, or share a `.md` file to StudyDroid from any app. **Decks → Copy AI prompt** gives a prompt that turns your notes into a deck.
Optional extra card fields for better tap exercises:

```md
gap: Ping sendet {ICMP}-Echo-Requests.
distractors: TCP, UDP, ARP
```

## Build

```sh
./gradlew testDebugUnitTest assembleRelease
```
