"""Builds a small file in the form of Overture's places.pmtiles, for the tests. The places in it are made up."""
import gzip, json, math, random, sys
import mapbox_vector_tile as mvt
from pmtiles.tile import Compression, TileType, zxy_to_tileid
from pmtiles.writer import Writer
Z = 14
def xy(lat, lon):
    n = 1 << Z; r = math.radians(lat)
    return (lon + 180) / 360 * n, (1 - math.asinh(math.tan(r)) / math.pi) / 2 * n
def place(name, lat, lon, hierarchy, conf=.8, addr='Gen. A.K. Vaidya Marg', phone='', web='', status='open', alternates=(), basic=None, common=None):
    t = {'id': '%032x' % random.getrandbits(128), '@name': name, 'names': json.dumps({'primary': name, 'common': common, 'rules': None}), 'basic_category': basic or hierarchy[-1],
         'taxonomy': json.dumps({'primary': hierarchy[-1], 'hierarchy': list(hierarchy), 'alternates': list(alternates)}), 'confidence': conf, 'version': 3, 'operating_status': status,
         'addresses': json.dumps([{'freeform': addr, 'locality': 'Mumbai', 'postcode': '400065', 'region': 'IN-MH', 'country': 'IN'}])}
    if phone: t['phones'] = json.dumps([phone])
    if web: t['websites'] = json.dumps([web])
    return lat, lon, t
FOOD = ('food_and_drink', 'restaurant'); FIN = ('services_and_business', 'financial_service')
random.seed(4)
P = [
 place('Sai Shraddha Veg Treat', 19.1745, 72.8770, FOOD + ('indian_restaurant',), phone='+912228400000', web='https://saishraddha.example'),
 place('Hotel Vaishali', 19.17398, 72.87602, FOOD), place('Dosa Corner', 19.1721, 72.8765, ('food_and_drink', 'casual_eatery', 'fast_food_restaurant'), conf=.62),
 place('Closed Kitchen', 19.1730, 72.8770, FOOD, status='permanently_closed'), place('Maybe Kitchen', 19.1731, 72.8771, FOOD, conf=.2),
 place('Filter Kaapi House', 19.1728, 72.8782, ('food_and_drink', 'non_alcoholic_beverage_venue', 'coffee_shop')), place('Net Point', 19.1729, 72.8783, ('food_and_drink', 'casual_eatery', 'cafe', 'internet_cafe')),
 place('State Bank of India ATM', 19.1738, 72.8776, FIN + ('atm',)), place('Bank of Baroda', 19.1712, 72.8761, FIN + ('bank_or_credit_union',), alternates=('atm',)), place('Axis Bank', 19.1713, 72.8790, FIN + ('bank_or_credit_union',)),
 place('Wellness Forever', 19.1741, 72.8759, ('shopping', 'specialty_store', 'pharmacy_and_drug_store', 'pharmacy')), place('Sri Krishna Sweets', 19.1744, 72.8781, ('food_and_drink', 'casual_eatery', 'candy_store', 'indian_sweets_shop')),
 place('श्री गणेश भोजनालय', 19.1719, 72.8772, FOOD, common={'en': 'Shri Ganesh Bhojnalay'}),
]
tiles = {}
for la, lo, t in P:
    x, y = xy(la, lo); tiles.setdefault((int(x), int(y)), []).append({'geometry': 'POINT(%d %d)' % (round((x % 1) * 4096), round((y % 1) * 4096)), 'properties': t})
raw = {zxy_to_tileid(Z, *k): gzip.compress(mvt.encode([{'name': 'place', 'features': v}], default_options={'y_coord_down': True, 'extents': 4096})) for k, v in tiles.items()}
# Enough other tiles that the list no longer fits in one piece, as in the real file.
for i in random.sample(range(94968953, 300000000), 9000): raw.setdefault(i, b'x' * random.randint(1, 9))
with open(sys.argv[1], 'wb') as f:
    w = Writer(f)
    for k in sorted(raw): w.write_tile(k, raw[k])
    w.finalize({'tile_type': TileType.MVT, 'tile_compression': Compression.GZIP, 'min_zoom': 0, 'max_zoom': 14, 'min_lon_e7': -1800000000, 'min_lat_e7': -850000000, 'max_lon_e7': 1800000000, 'max_lat_e7': 850000000, 'center_zoom': 0, 'center_lon_e7': 0, 'center_lat_e7': 0}, {})
# The same neighbourhood as the map tiles have it.
def poi(name, lat, lon, cls, sub, osm, kind=1): return lat, lon, osm * 10 + kind, {k: v for k, v in {'name': name, 'name:latin': name, 'class': cls, 'subclass': sub, 'rank': 12}.items() if v != ''}
M = {}
for la, lo, i, t in [poi('Hotel Vaishali', 19.17400, 72.87600, 'restaurant', 'restaurant', 501), poi('Sagar Ratna', 19.1734, 72.8768, 'restaurant', 'restaurant', 502, 2), poi('', 19.17382, 72.87755, 'atm', 'atm', 503), poi('Café Coffee Day', 19.1717, 72.8793, 'cafe', 'cafe', 504),
    poi('Ganesh Mandir', 19.1732, 72.8761, 'place_of_worship', 'hindu', 505), poi('Hospital Vedant', 19.1742, 72.8783, 'bus', 'bus_stop', 506), poi('', 19.1739, 72.8779, 'restaurant', 'restaurant', 507), poi('', 19.1725, 72.8775, 'gate', 'gate', 508)]:
    x, y = xy(la, lo); M.setdefault((int(x), int(y)), []).append({'geometry': 'POINT(%d %d)' % (round((x % 1) * 4096), round((y % 1) * 4096)), 'properties': t, 'id': i})
for (x, y), v in M.items(): open('%s/poi-%d-%d.pbf' % (sys.argv[2], x, y), 'wb').write(gzip.compress(mvt.encode([{'name': 'poi', 'features': v}], default_options={'y_coord_down': True, 'extents': 4096})))
