package app.naksha.core

/** What can be added to the map, in the words people use for it. */
object Sorts {
    /** [words] are other names somebody may type. A settled place has no opening hours but needs a name. */
    class Sort(val label: String, val tags: String, val group: String, val words: String = "") {
        val settled get() = tags.startsWith("place=")
        val plain get() = group == "Useful things" || group == "Nature"
        val map: Map<String, String> get() = tags.split(";").associate { it.substringBefore('=') to it.substringAfter('=') }
    }

    val all: List<Sort> = listOf(
        "Places people live" to listOf("Village|place=village|gaon gram", "Hamlet or tola|place=hamlet|tola tole dhani para wadi pada", "Neighbourhood|place=neighbourhood|mohalla nagar colony area", "Town|place=town|kasba", "Single farm or house|place=isolated_dwelling|", "Named spot, nobody lives there|place=locality|chowk maidan"),
        "Food and drink" to listOf("Restaurant|amenity=restaurant|dhaba hotel bhojanalaya", "Café|amenity=cafe|coffee", "Tea stall|amenity=cafe;cuisine=tea|chai tapri", "Fast food|amenity=fast_food|snacks chaat vada pav", "Sweet shop|shop=confectionery|mithai halwai", "Bakery|shop=bakery|", "Ice cream|amenity=ice_cream|kulfi", "Bar|amenity=bar|daru pub"),
        "Shops" to listOf("Grocery shop|shop=convenience|kirana general store", "Supermarket|shop=supermarket|mart", "Vegetables and fruit|shop=greengrocer|sabzi phal", "Market|amenity=marketplace|bazaar haat mandi", "Dairy|shop=dairy|milk doodh booth", "Butcher|shop=butcher|meat chicken mutton", "Clothes shop|shop=clothes|kapda garments saree", "Tailor|shop=tailor|darzi", "Shoe shop|shop=shoes|footwear", "Jeweller|shop=jewelry|sonar gold", "Mobile shop|shop=mobile_phone|recharge", "Electronics|shop=electronics|tv", "Electrical shop|shop=electrical|bijli", "Hardware|shop=hardware|paint cement", "Furniture|shop=furniture|", "Stationery|shop=stationery|", "Books|shop=books|kitab", "Farm supplies|shop=agrarian|seeds beej khad fertiliser", "Optician|shop=optician|glasses chashma", "Photocopy|shop=copyshop|xerox print", "Shopping mall|shop=mall|"),
        "Services" to listOf("Bank|amenity=bank|", "ATM|amenity=atm|cash", "Post office|amenity=post_office|dak ghar", "Hairdresser|shop=hairdresser|salon nai barber", "Beauty parlour|shop=beauty|", "Laundry|shop=laundry|dhobi", "Flour mill|craft=grinding_mill|atta chakki", "Internet café|amenity=internet_cafe|cyber csc", "Travel agency|shop=travel_agency|", "Motorcycle repair|shop=motorcycle_repair|mechanic garage bike", "Car repair|shop=car_repair|mechanic garage", "Tyre shop|shop=tyres|puncture", "Cycle shop|shop=bicycle|", "Marriage hall|amenity=events_venue|banquet lawn vivah"),
        "Health" to listOf("Chemist|amenity=pharmacy|medical dawa pharmacy", "Clinic|amenity=clinic|sub-centre phc dispensary", "Hospital|amenity=hospital|aspatal", "Doctor|amenity=doctors|", "Dentist|amenity=dentist|dant", "Vet|amenity=veterinary|pashu animal"),
        "Learning" to listOf("School|amenity=school|vidyalaya", "Anganwadi|amenity=childcare|creche balwadi", "Nursery|amenity=kindergarten|play school", "College|amenity=college|", "Coaching class|amenity=prep_school|tuition", "Library|amenity=library|pustakalaya"),
        "Prayer" to listOf("Temple|amenity=place_of_worship;religion=hindu|mandir", "Mosque|amenity=place_of_worship;religion=muslim|masjid", "Church|amenity=place_of_worship;religion=christian|girja", "Gurdwara|amenity=place_of_worship;religion=sikh|", "Buddhist temple|amenity=place_of_worship;religion=buddhist|vihar stupa", "Jain temple|amenity=place_of_worship;religion=jain|derasar", "Cremation ground|amenity=crematorium|shmashan", "Cemetery|landuse=cemetery|kabristan"),
        "Public" to listOf("Government office|office=government|panchayat bhavan block tehsil", "Community hall|amenity=community_centre|samudayik bhavan", "Police|amenity=police|thana chowki", "Fire station|amenity=fire_station|", "Petrol pump|amenity=fuel|diesel cng", "EV charging|amenity=charging_station|", "Parking|amenity=parking|", "Bus stop|highway=bus_stop|", "Auto or taxi stand|amenity=taxi|rickshaw"),
        "Useful things" to listOf("Toilets|amenity=toilets|shauchalaya sulabh", "Drinking water|amenity=drinking_water|tap nal", "Hand pump|man_made=water_well;pump=manual|chapakal", "Well|man_made=water_well|kuan", "Bench|amenity=bench|", "Rubbish bin|amenity=waste_basket|dustbin", "Shelter|amenity=shelter|"),
        "Stay and leisure" to listOf("Hotel|tourism=hotel|lodge", "Guest house|tourism=guest_house|homestay dharamshala", "Hostel|tourism=hostel|", "Park|leisure=park|garden udyan bagicha", "Playground|leisure=playground|", "Sports ground|leisure=pitch|cricket maidan", "Gym|leisure=fitness_centre|akhada", "Cinema|amenity=cinema|", "Museum|tourism=museum|", "Sight|tourism=attraction|"),
        "Nature" to listOf("Viewpoint|tourism=viewpoint|", "Peak|natural=peak|pahad hill", "Pond|natural=water;water=pond|talab pokhar", "Spring|natural=spring|jharna", "Waterfall|waterway=waterfall|", "Cave|natural=cave_entrance|gufa", "Beach|natural=beach|", "Big tree|natural=tree|banyan peepal bargad"),
    ).flatMap { (g, l) -> l.map { val (a, b, c) = it.split("|"); Sort(a, b, g, c) } }

    val groups = all.map { it.group }.distinct()
    /** What is asked for most often. */
    val first = listOf("Village", "Hamlet or tola", "Grocery shop", "Restaurant", "Chemist", "Temple", "School", "ATM")

    fun of(label: String) = all.firstOrNull { it.label == label }
    fun find(q: String): List<Sort> {
        val w = q.lowercase().trim()
        if (w.isEmpty()) return all
        fun rank(s: Sort): Int { val n = s.label.lowercase(); return if (n.startsWith(w)) 0 else if (n.split(' ').any { it.startsWith(w) }) 1 else if (s.words.split(' ').any { it.startsWith(w) }) 2 else if (w.length > 3 && w in n) 3 else 9 }
        return all.map { it to rank(it) }.filter { it.second < 9 }.sortedBy { it.second }.map { it.first }
    }
}
