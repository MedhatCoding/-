# Adhkar library sources

## Arabic text data
- `athkar.json`, `quran_duas.json`, `sunnah_duas.json`, `ruqiya.json`, and `allah_names.json` are sourced from https://github.com/ModatherAli/open-azkar
- The upstream repository includes a CC0 1.0 dedication in its LICENSE file. Text content is packaged for offline use.
- The app keeps morning, evening, sleep, waking, and post-prayer categories separate. Text and repeat counts are read from the upstream JSON. The additional files provide Quranic supplications, Sunnah supplications, ruqya entries, and the 82 names included by the upstream dataset.

## Audio catalogue
The app offers the following 11 MP3 tracks from the Makkah Live / Internet Archive collection:
https://makkahlive.net/en/audio/morning-evening-adhkar

The source page describes the files as free MP3 downloads for personal listening. The app streams the tracks or lets the user download them to the app's private external-files directory for offline personal listening. The MP3s are not bundled into the APK or redistributed by this repository.

Tracks:
1. Wake-up adhkar — Mishary Al-Afasy
2. Day and night adhkar — Nasser Al-Qatami
3. Morning adhkar — Mishary Al-Afasy
4. Evening adhkar — Mishary Al-Afasy
5. Morning adhkar — Fares Abbad
6. Evening adhkar — Fares Abbad
7. Morning adhkar — Muhammad Jibril
8. Evening adhkar — Muhammad Jibril
9. Morning adhkar — reciter not identified by source
10. Evening adhkar — reciter not identified by source
11. Before-sleep adhkar — Mishary Al-Afasy

The source page currently does not identify the reciter for tracks 9 and 10; the app labels them accordingly rather than guessing.

## Additional researched sources (not bundled)
- IslamHouse: https://islamhouse.com/ar/audios/327603/ — multiple editions of evening adhkar by Mishary Al-Afasy. The page explicitly states that it preserves intellectual-property rights; these files are not mirrored into the app.
- TVQuran: https://www.tvquran.com/ar/selection/5/أذكار-الصباح — morning adhkar by Fares Abbad; site states all rights reserved, so not mirrored.
- Ashefaa: https://www.ashefaa.com/play-14410.html and https://www.ashefaa.com/play-14738.html — separate morning/evening MP3 listings by Mishary Al-Afasy; no clear redistribution license found, so not mirrored.
- DoaaTV: https://doaatv.com/listen/82/ — related recordings include Hani Muhammad Nasr and Fares Abbad; no clear redistribution license found, so not mirrored.
- Islamweb: https://audio.islamweb.net/audio/index.php?audioid=146979 — separate morning and evening tracks by Mishary Al-Afasy; no clear redistribution license found, so not mirrored.

No TTS or AI-generated audio is used. Quran recitation files are not used as adhkar audio.
