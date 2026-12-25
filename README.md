# Naksha

A light map app for India on open data: search, places nearby, directions, trains, metro, buses, treks and offline maps.
Written in Kotlin with plain Android views; the app is about 10 MB. The map is drawn by MapLibre Native.

**[Get the newest version](https://github.com/abhi-da/naksha/releases/latest)** (Android 8 or later, 64-bit) ·
[Privacy](PRIVACY.md) · [How to help](CONTRIBUTING.md)

What is missing on the map can be added in the app, under **Contribute**. It goes to OpenStreetMap and helps every app that uses it.

This is a hobby project. It is not linked to Indian Railways, any transport company, OpenStreetMap or Google. Train, bus and fare data are
unofficial and can be wrong. Written with the help of an AI assistant (Claude).

## Where things are

| Folder | What it holds |
|---|---|
| `app/src/main/java/app/naksha/core` | Geometry, opening hours, link reading, guidance. No Android code, tested in `tests` |
| `.../net` | Requests to the servers, the map's own network layer, the area download |
| `.../store` | Settings, saved places, offline tiles and the name index |
| `.../nav` | Position, the trip under way, the voice, the get-off alarm and reminders |
| `.../ui` | The screens. `Shell` holds them, `Sheet` is the panel at the bottom, `LibreMap` is the map |
| `tools` | Scripts that make the map styles, map symbols, map letters and `Icons.kt` |
| `tests` | `CoreTest.kt`, `TrainTest.kt`, `WayTest.kt`, `OsmTest.kt`, `LiveTest.kt` `TrailTest.kt` and `WarnTest.kt` for the logic, `screens` for the screens |

## Building

Open the folder in Android Studio, or run `gradle assembleRelease` with JDK 17.
The key that signs releases is not in this repository. To sign, set `NAKSHA_KEYSTORE` (path) and `NAKSHA_PASSWORD`.
Every version has to be signed with the same key, or it cannot be installed over the old one.

## Servers

| Purpose | Server |
|---|---|
| Map tiles | OpenFreeMap |
| Search | Photon, by komoot |
| Place details | Nominatim |
| Nearby places | The map tiles (OpenStreetMap) at once, Overture Maps, then Overpass for opening hours |
| Routes | Valhalla, hosted by FOSSGIS |
| Lanes, speed limits | Valhalla, with the route |
| Weather, rain, air quality | Open-Meteo |
| Road data for offline directions | brouter.de |
| Traffic, only with your own key | TomTom |
| Buses, live and by timetable | reclaim.city |
| Trails, forts, peaks, villages | Overpass, with two more public servers if it is full |
| Heights | Terrain Tiles on AWS |
| Official warnings | SACHET, NDMA of India (public feed) |
| Waves, tides, rivers | Open-Meteo marine and flood |
| Street photos, only with your own token | Mapillary |
| Planes in the air | adsb.lol (ODbL) |
| Live trains, only with your own key | RailRadar |
| Corrections | OpenStreetMap |
| Pictures | Wikidata and Wikimedia Commons |
| Satellite, terrain | EOX (non-commercial use only), Terrain Tiles on AWS |

They are free public servers for moderate use. The limits count for all users of the app together; Nominatim, for example, allows one request
a second ([policy](https://operations.osmfoundation.org/policies/nominatim/)). `servers.json` in this repository can move every copy of the app to
another server within a day, without an update. When the app grows, run own servers and change the addresses there.

## Colours and letters of the map

Edit the palettes at the top of `tools/make_style.py` and run it.

## Trains and metro

`app/src/main/assets/transit` holds one file per city (18 cities) and `india.bin` with 3,578 long-distance trains.

| File | Made by | From |
|---|---|---|
| `mumbai.bin` and the other cities | `tools/make_transit.py` | github.com/reclaimchennai/India_GTFS and github.com/TracksideTransport/Mumbai-Suburban-Rail-GTFS, both ODbL |
| `india.bin` | `tools/make_india.py` | "Trains at a Glance 2026", read by github.com/shubhamyadav8901/railways-mcp, Apache 2.0 |

Run them again when new timetables come out. 19 Mumbai locals have times in the source that are 12 hours out; the script
mends them from the train's other stops. The monorail is left out because its file has no running days.
`core/Trains.kt` plans the trips, `core/India.kt` finds long-distance trains. `airports.bin` is made from OurAirports
(public domain).

## Where is my train, buses, planes

`core/Run.kt` places a train on its line in three ways: by the timetable, by the phone's own GPS on board (no internet),
or by a RailRadar answer. The railway offers no live data for apps and forbids reading NTES by machine, so the app only
opens that site. RailRadar gives 500 questions a month, so the app asks only on a tap.

`net/Live.kt` reads the buses. The Mumbai timetable has buses crossing the city at 60 km/h; `Buses.honest` replaces such
times with 16 km/h and the app then says "about". `tests/LiveTest.kt` holds answers the service really gave.

## Hills and treks

`core/Relief.kt` draws the hill colours, shadows and contour lines on the phone from open height data; `net/MapNet.kt`
answers the map's requests to `relief.naksha.invalid` and `contour.naksha.invalid` with them. Nothing is sent there.
`core/Trail.kt` joins trails, reads and writes GPX, works out climb, time and grade, and records. `net/Trails.kt` finds
trails in OpenStreetMap. AllTrails has no open interface and does not allow copying, so it is not used; people can open
GPX files of their own. Recorded treks are GPX files in the app's own folder and reach others only by sharing.

## Warnings, water, street photos

`net/Warn.kt` holds all three. The SACHET feed has only headlines, so each warning that may still hold is fetched once
with its exact area and kept; whether you, a route or a trek is inside is worked out on the phone, and your position is
not sent to SACHET. It is looked up at most every 20 minutes and only while the app is open.

## Offline directions

`brouter` is the source of BRouter (MIT licence). `app/src/main/java/btools/router/Bridge.java` is the only part of that
package written for this app. The rules for each vehicle are in `app/src/main/assets/router/*.brf`; the speeds of city
roads are set there. Road data comes from brouter.de in squares of 5 by 5 degrees and is made from OpenStreetMap.

## Keys and accounts

The TomTom, RailRadar and Mapillary keys and the OpenStreetMap sign-in are typed in on the phone and kept in `keys.xml`, which backups leave out.
Nothing of the kind belongs into the source.

## Before every release

Run `tools/jnicheck.py` on the finished APK. It checks that every Java method which the map's native library calls by
name is still there after shrinking. Version 1.0 crashed on the first position because nine of them were removed.

## Nearby places (1.6)

`net/Around.kt` reads places out of the OpenFreeMap tiles and out of Overture's `places.pmtiles` (HTTP ranges only, never the
whole 20 GB file). The newest edition is looked up once a week. A tile's places are kept on the phone for 30 days.
Overpass servers are asked one after another without waiting for the slow one to fail (`Services.over`).
Nothing is taken from Google Maps: its terms do not allow it, and OpenStreetMap does not accept such data. The app only opens Google Maps.
Overture places are never sent to OpenStreetMap by the app; somebody who has been there types in what they saw.
`tools/make_places_sample.py` makes the test data.

## New in 1.7

- `core/Door.kt`: one trip from door to door. It takes the train and metro plan of `Trains`, puts buses (reclaim.city) in place of autos, and drops what is worse in every way.
- `core/Fares.kt`: official auto and taxi fares with the date of each rate. Checked on 25 December 2026. Kolkata's rate is old and unconfirmed; Jaipur, Nagpur and Lucknow have none because no current official rate was confirmed.
- `core/Takeout.kt`: reads Google Takeout. Places brought from there are never sent to OpenStreetMap.
- `core/Days.kt`, `nav/Diary.kt`: the private timeline. Off by default; files stay in the app's own folder and out of Android's cloud backup.
- `store/Backup.kt`: one JSON file. Keys and tokens are never in it.
- `net/Things.kt`: Wikivoyage, Wikipedia and OpenStreetMap joined into "Things to do".
- `Services.lit`, `gaps`, `notes`: lit roads, missing details and open questions on OpenStreetMap.

## New in 1.8

- `ui/Fix.kt`: the Contribute tab, the form for adding a place, reports, and what you gave (kept on the phone).
- `core/Sorts.kt`: about 100 kinds of places with their OpenStreetMap tags and the Indian words for them. What fits none goes as a note in the user's own words, never as an invented tag.
- `net/Villages.kt`: towns and villages of India from GeoNames (CC BY 4.0). The user downloads `IN.zip` once from download.geonames.org; it is packed and searched on the phone. Names are compared by their sound, so "Sonajore" finds "Sonajor". The spot and name are never filled into the form: the user puts the pin and types the name.
- Before a place is added, the app looks whether the same name is already near the pin.
- Crash reports of an older version are deleted at the first start of a new one.

## Licence

The app: GNU General Public License, version 3 or later (`LICENSE`). Parts by others keep their own licences, see `licences`.
Map data: © OpenStreetMap contributors, Open Database Licence. All other sources are named in the app under Settings, Credits.
