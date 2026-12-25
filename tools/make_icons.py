"""Copies the outlines of the Phosphor icons the app uses into Icons.kt.   usage: make_icons.py PHOSPHOR_ASSETS_DIR"""
import os, re, sys
A = sys.argv[1]
R = dict(search="magnifying-glass", mic="microphone", back="arrow-left", close="x", house="house-simple", work="briefcase", star="star", share="share-network", phone="phone", web="globe-simple", clock="clock",
    pin="map-pin", go="navigation-arrow", car="car-profile", moto="motorcycle", walk="person-simple-walk", cycle="bicycle", swap="arrows-down-up", plus="plus", dots="dots-three-vertical", layers="stack", gear="gear-six", down="cloud-arrow-down",
    trash="trash", right="caret-right", expand="caret-down", recent="clock-counter-clockwise", locate="crosshair-simple", play="play", list="list-bullets", sound="speaker-high", mute="speaker-slash", whole="path", copy="copy", wheel="wheelchair", fork="fork-knife", cup="coffee",
    fuel="gas-pump", cash="money", pill="pill", cart="shopping-cart-simple", train="train", cross="first-aid", parking="letter-circle-p", toilet="toilet", bed="bed", camera="camera", bus="bus", tree="tree", school="graduation-cap", shop="storefront", book="books", film="film-slate", pray="hands-praying",
    edit="pencil-simple", offline="wifi-slash", check="check", climb="mountains", castle="castle-turret", record="record", pause="pause", mail="envelope-simple", city="buildings", road="road-horizon", boat="boat", cube="cube", map="map-trifold", planet="planet", info="info", crash="bug", plane="airplane-tilt", hidden="crosshair", mask="mask-happy", sport="soccer-ball", paw="paw-print", charge="charging-station", gym="barbell", salon="scissors", sweet="cake", bar="martini", police="shield-star", more="squares-four", ruler="ruler", undo="arrow-u-up-left", note="note-pencil", send="paper-plane-tilt", folder="bookmarks-simple", sun="sun", moon="moon", cloud="cloud", cloudsun="cloud-sun", rain="cloud-rain", storm="cloud-lightning", fog="cloud-fog", snow="cloud-snow", air="wind", image="image", bell="bell", calendar="calendar-check", key="key", google="arrow-square-out", traffic="traffic-signal", metro="train-regional", rupee="currency-inr", flag="flag", user="user-circle", wand="magic-wand", warn="warning", up="caret-up")
F = dict(star_on="star", go_on="navigation-arrow", locate_on="navigation-arrow", mic_on="microphone", home_on="house-simple", work_on="briefcase", parking_on="letter-circle-p", pin_on="map-pin")
out = ["package app.naksha.ui", "", "/** Icon outlines from Phosphor Icons (MIT licence), on a 256 grid. Written by tools/make_icons.py. */", "object Icons {", "    val all: Map<String, String> = mapOf("]
for style, m in (("regular", R), ("fill", F)):
    for k, n in m.items():
        s = open(os.path.join(A, style, n + ("" if style == "regular" else "-" + style) + ".svg")).read()
        out.append(f'        "{k}" to "{" ".join(re.findall(r" d=.([^\"]+)", s))}",')
out += ["    )", "}", ""]
open(os.path.join(os.path.dirname(__file__), "../app/src/main/java/app/naksha/ui/Icons.kt"), "w").write("\n".join(out))
print(len(R) + len(F), "icons")
