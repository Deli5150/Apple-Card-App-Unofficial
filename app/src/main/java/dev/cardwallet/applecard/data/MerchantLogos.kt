package dev.cardwallet.applecard.data

/**
 * Maps a merchant name (as it appears in Apple Card exports) to that merchant's website domain,
 * so its logo can be shown. Known merchants come from the table; others fall back to a guess
 * ("Glaze By Raycast" → raycast.com via the last brand word, "Zara" → zara.com).
 */
object MerchantLogos {

    private val known: Map<String, String> = mapOf(
        // food & drink
        "mcdonalds" to "mcdonalds.com", "starbucks" to "starbucks.com", "dominos" to "dominos.com", "dominospizza" to "dominos.com",
        "pizzahut" to "pizzahut.com", "papajohns" to "papajohns.com", "wendys" to "wendys.com", "burgerking" to "bk.com",
        "tacobell" to "tacobell.com", "chipotle" to "chipotle.com", "chickfila" to "chick-fil-a.com", "subway" to "subway.com",
        "dunkin" to "dunkindonuts.com", "dunkindonuts" to "dunkindonuts.com", "kfc" to "kfc.com", "popeyes" to "popeyes.com",
        "fiveguys" to "fiveguys.com", "shakeshack" to "shakeshack.com", "panerabread" to "panerabread.com", "panera" to "panerabread.com",
        "sweetgreen" to "sweetgreen.com", "chilis" to "chilis.com", "applebees" to "applebees.com", "olivegarden" to "olivegarden.com",
        "ihop" to "ihop.com", "dennys" to "dennys.com", "wingstop" to "wingstop.com", "jerseymikes" to "jerseymikes.com",
        "jimmyjohns" to "jimmyjohns.com", "arbys" to "arbys.com", "sonic" to "sonicdrivein.com", "whitecastle" to "whitecastle.com",
        "doordash" to "doordash.com", "ubereats" to "ubereats.com", "grubhub" to "grubhub.com", "seamless" to "seamless.com",
        "instacart" to "instacart.com", "postmates" to "postmates.com",
        // groceries & retail
        "walmart" to "walmart.com", "target" to "target.com", "costco" to "costco.com", "samsclub" to "samsclub.com",
        "wholefoods" to "wholefoodsmarket.com", "wholefoodsmarket" to "wholefoodsmarket.com", "traderjoes" to "traderjoes.com",
        "kroger" to "kroger.com", "safeway" to "safeway.com", "publix" to "publix.com", "aldi" to "aldi.us", "wegmans" to "wegmans.com",
        "stopandshop" to "stopandshop.com", "shoprite" to "shoprite.com", "cvs" to "cvs.com", "cvspharmacy" to "cvs.com",
        "walgreens" to "walgreens.com", "riteaid" to "riteaid.com", "amazon" to "amazon.com", "amazoncom" to "amazon.com",
        "amazonmktpl" to "amazon.com", "amazonmarketplace" to "amazon.com", "amazonprime" to "amazon.com", "ebay" to "ebay.com",
        "etsy" to "etsy.com", "bestbuy" to "bestbuy.com", "homedepot" to "homedepot.com", "thehomedepot" to "homedepot.com",
        "lowes" to "lowes.com", "ikea" to "ikea.com", "macys" to "macys.com", "nordstrom" to "nordstrom.com", "kohls" to "kohls.com",
        "tjmaxx" to "tjmaxx.com", "marshalls" to "marshalls.com", "ross" to "rossstores.com", "zara" to "zara.com", "hm" to "hm.com",
        "uniqlo" to "uniqlo.com", "gap" to "gap.com", "oldnavy" to "oldnavy.com", "nike" to "nike.com", "adidas" to "adidas.com",
        "sephora" to "sephora.com", "ulta" to "ulta.com", "ultabeauty" to "ulta.com", "gamestop" to "gamestop.com",
        "dollartree" to "dollartree.com", "dollargeneral" to "dollargeneral.com", "fivebelow" to "fivebelow.com", "shein" to "shein.com",
        "temu" to "temu.com", "wayfair" to "wayfair.com", "chewy" to "chewy.com", "petco" to "petco.com", "petsmart" to "petsmart.com",
        "staples" to "staples.com", "michaels" to "michaels.com", "ayn" to "ayntec.com",
        // tech, games & entertainment
        "apple" to "apple.com", "applestore" to "apple.com", "applecom" to "apple.com", "applecombill" to "apple.com",
        "google" to "google.com", "googleplay" to "play.google.com", "youtube" to "youtube.com", "youtubepremium" to "youtube.com",
        "microsoft" to "microsoft.com", "xbox" to "xbox.com", "playstation" to "playstation.com", "sonyplaystation" to "playstation.com",
        "nintendo" to "nintendo.com", "steam" to "steampowered.com", "steampowered" to "steampowered.com", "valve" to "steampowered.com",
        "epicgames" to "epicgames.com", "riotgames" to "riotgames.com", "blizzard" to "blizzard.com", "roblox" to "roblox.com",
        "twitch" to "twitch.tv", "netflix" to "netflix.com", "hulu" to "hulu.com", "disney" to "disneyplus.com", "disneyplus" to "disneyplus.com",
        "max" to "max.com", "hbomax" to "max.com", "paramount" to "paramountplus.com", "paramountplus" to "paramountplus.com",
        "peacock" to "peacocktv.com", "spotify" to "spotify.com", "audible" to "audible.com", "kindle" to "amazon.com",
        "adobe" to "adobe.com", "dropbox" to "dropbox.com", "openai" to "openai.com", "chatgpt" to "openai.com", "anthropic" to "anthropic.com",
        "github" to "github.com", "notion" to "notion.so", "canva" to "canva.com", "patreon" to "patreon.com", "discord" to "discord.com",
        "raycast" to "raycast.com", "glazebyraycast" to "raycast.com", "setapp" to "setapp.com", "1password" to "1password.com",
        "amc" to "amctheatres.com", "amctheatres" to "amctheatres.com", "regal" to "regmovies.com", "ticketmaster" to "ticketmaster.com",
        "stubhub" to "stubhub.com", "fandango" to "fandango.com",
        // transport & travel
        "uber" to "uber.com", "lyft" to "lyft.com", "teslasupercharger" to "tesla.com", "tesla" to "tesla.com",
        "shell" to "shell.com", "exxon" to "exxon.com", "exxonmobil" to "exxon.com", "mobil" to "exxon.com", "chevron" to "chevron.com",
        "bp" to "bp.com", "sunoco" to "sunoco.com", "speedway" to "speedway.com", "wawa" to "wawa.com", "sheetz" to "sheetz.com",
        "7eleven" to "7-eleven.com", "circlek" to "circlek.com", "mta" to "mta.info", "nyctransit" to "mta.info", "omny" to "omny.info",
        "amtrak" to "amtrak.com", "delta" to "delta.com", "deltaairlines" to "delta.com", "united" to "united.com", "unitedairlines" to "united.com",
        "americanairlines" to "aa.com", "southwest" to "southwest.com", "southwestairlines" to "southwest.com", "jetblue" to "jetblue.com",
        "spirit" to "spirit.com", "frontier" to "flyfrontier.com", "airbnb" to "airbnb.com", "expedia" to "expedia.com",
        "bookingcom" to "booking.com", "hotels" to "hotels.com", "marriott" to "marriott.com", "hilton" to "hilton.com", "hyatt" to "hyatt.com",
        "hertz" to "hertz.com", "enterprise" to "enterprise.com", "avis" to "avis.com", "parkmobile" to "parkmobile.io", "spothero" to "spothero.com",
        "ezpass" to "e-zpassny.com", "chargepoint" to "chargepoint.com", "electrifyamerica" to "electrifyamerica.com", "evgo" to "evgo.com",
        // services & telecom
        "verizon" to "verizon.com", "att" to "att.com", "tmobile" to "t-mobile.com", "comcast" to "xfinity.com", "xfinity" to "xfinity.com",
        "spectrum" to "spectrum.com", "optimum" to "optimum.net", "mintmobile" to "mintmobile.com", "visible" to "visible.com",
        "geico" to "geico.com", "progressive" to "progressive.com", "statefarm" to "statefarm.com", "allstate" to "allstate.com",
        "lemonade" to "lemonade.com", "venmo" to "venmo.com", "paypal" to "paypal.com", "cashapp" to "cash.app", "zelle" to "zellepay.com",
        "planetfitness" to "planetfitness.com", "equinox" to "equinox.com", "peloton" to "onepeloton.com", "classpass" to "classpass.com",
        "usps" to "usps.com", "ups" to "ups.com", "fedex" to "fedex.com", "squarespace" to "squarespace.com", "godaddy" to "godaddy.com",
        "namecheap" to "namecheap.com", "cloudflare" to "cloudflare.com",
    )

    /** Words that describe the business type rather than the brand. */
    private val noise = setOf(
        "inc", "llc", "co", "corp", "company", "ltd", "the", "store", "stores", "shop", "online", "www", "com", "us", "usa",
        "restaurant", "restaurants", "cafe", "coffee", "pizza", "market", "supermarket", "pharmacy", "gas", "station",
        "payment", "purchase", "pos", "debit", "by", "of", "and", "nyc", "ny",
    )

    private fun key(s: String) = s.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }

    /** The merchant's domain, or null for things that have no brand (payments, interest, Daily Cash). */
    fun domainFor(merchant: String, type: TxType = TxType.PURCHASE): String? {
        if (type == TxType.PAYMENT || type == TxType.INTEREST || type == TxType.DAILY_CASH || type == TxType.FEE) return null
        val raw = merchant.trim()
        if (raw.isEmpty()) return null
        known[key(raw)]?.let { return it }
        // "Apple Store Fifth Ave", "Amazon Mktpl*2X4…", "Steam Purchase": try word prefixes, longest first
        val words = raw.split(Regex("[^A-Za-z0-9'&]+")).filter { it.isNotBlank() }
        for (n in words.size downTo 1) known[key(words.take(n).joinToString(""))]?.let { return it }
        // Any single known brand word inside the name ("Glaze By Raycast" → raycast)
        words.firstNotNullOfOrNull { known[key(it)] }?.let { return it }
        // Guess brand.com from the meaningful words
        val brand = words.map { key(it) }.filter { it.length > 1 && it !in noise && !it.all(Char::isDigit) }
        if (brand.isEmpty()) return null
        return brand.take(2).joinToString("") + ".com"
    }
}
