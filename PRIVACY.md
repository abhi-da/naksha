# Privacy

Naksha has no accounts of its own, no advertising and no tracking. There is no Naksha server that collects anything.

**What stays on your phone.** Saved and recent places, home and work, the timeline (off until you switch it on), recorded treks,
and what the app learns from your trips. The timeline is also kept out of Android's cloud backup.

**What leaves your phone.** A map app has to ask for the map. The servers below see your internet address, as any website does.

| What | Who gets it |
|---|---|
| The part of the map you look at | OpenFreeMap, Overture Maps, EOX (satellite), Terrain Tiles on AWS |
| What you search for, and roughly where the map is | Photon (komoot) |
| A place you open or a point you choose | Nominatim, Photon, Overpass servers, Wikimedia |
| Start and end of a route | Valhalla (FOSSGIS); reclaim.city for buses |
| Position for weather, warnings, planes, buses | Open-Meteo, SACHET, adsb.lol, reclaim.city |
| Once a day, a small file with server addresses and the newest version | GitHub |
| Only if you enter a key: traffic, live trains, street photos | TomTom, RailRadar, Mapillary |

**What becomes public.** Places, corrections, notes and treks that you send go to OpenStreetMap. They are public there, for good, with your
OpenStreetMap user name. You sign in on openstreetmap.org; the app never sees your password.

**Permissions.** Location shows where you are and guides you. Location in the background is asked for only if you switch the timeline on.
Notifications are for guidance and reminders.

Questions: open an issue at https://github.com/abhi-da/naksha/issues
