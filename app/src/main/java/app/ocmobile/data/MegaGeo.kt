package app.ocmobile.data

/**
 * Where a site is, roughly, for Mega search's planet: well-known sites by where the company sits,
 * the rest by the country of their domain ending. A .com nobody here knows gets no place: Earth
 * keeps turning on its own instead of pointing somewhere made up. Offline on purpose: looking up
 * server addresses would mean another request for every page the agent opens.
 */
object MegaGeo {
    class Place(val city: String, val lat: Double, val lon: Double)

    fun locate(host: String): Place? {
        val h = host.lowercase().removePrefix("www.").removePrefix("m.").removePrefix("en.")
        SITES.entries.firstOrNull { (d, _) -> h == d || h.endsWith(".$d") }?.let { return it.value }
        val tld = h.substringAfterLast('.', "")
        // two-level endings like co.uk / com.br end in the country code anyway
        return TLD[tld]
    }

    private fun p(city: String, lat: Double, lon: Double) = Place(city, lat, lon)
    private val SF = p("San Francisco", 37.77, -122.42)
    private val MV = p("Mountain View", 37.39, -122.08)
    private val SEA = p("Seattle", 47.61, -122.33)
    private val NY = p("New York", 40.71, -74.01)
    private val MOW = p("Moscow", 55.75, 37.62)

    private val SITES = linkedMapOf(
        "google.com" to MV, "youtube.com" to p("San Bruno", 37.63, -122.41), "github.com" to SF, "githubusercontent.com" to SF,
        "reddit.com" to SF, "twitter.com" to SF, "x.com" to SF, "medium.com" to SF, "stackoverflow.com" to NY,
        "stackexchange.com" to NY, "wikipedia.org" to SF, "wikimedia.org" to SF, "archive.org" to SF,
        "amazon.com" to SEA, "microsoft.com" to p("Redmond", 47.67, -122.12), "apple.com" to p("Cupertino", 37.32, -122.03),
        "meta.com" to p("Menlo Park", 37.45, -122.18), "facebook.com" to p("Menlo Park", 37.45, -122.18), "instagram.com" to p("Menlo Park", 37.45, -122.18),
        "openai.com" to SF, "anthropic.com" to SF, "huggingface.co" to NY, "arxiv.org" to p("Ithaca", 42.44, -76.5),
        "nytimes.com" to NY, "bloomberg.com" to NY, "reuters.com" to p("London", 51.51, -0.13), "bbc.com" to p("London", 51.51, -0.13),
        "theguardian.com" to p("London", 51.51, -0.13), "ifixit.com" to p("San Luis Obispo", 35.28, -120.66),
        "theverge.com" to NY, "techcrunch.com" to SF, "arstechnica.com" to NY, "wired.com" to SF, "cnet.com" to SF,
        "npmjs.com" to SF, "pypi.org" to p("Wilmington", 39.74, -75.55), "mozilla.org" to SF, "developer.mozilla.org" to SF,
        "android.com" to MV, "kotlinlang.org" to p("Amsterdam", 52.37, 4.9), "jetbrains.com" to p("Prague", 50.08, 14.44),
        "spotify.com" to p("Stockholm", 59.33, 18.07), "booking.com" to p("Amsterdam", 52.37, 4.9),
        "habr.com" to MOW, "yandex.ru" to MOW, "ya.ru" to MOW, "vk.com" to p("Saint Petersburg", 59.94, 30.31), "dzen.ru" to MOW,
        "mail.ru" to MOW, "pikabu.ru" to MOW, "4pda.to" to MOW, "ixbt.com" to MOW, "dtf.ru" to MOW, "vc.ru" to MOW,
        "baidu.com" to p("Beijing", 39.9, 116.4), "zhihu.com" to p("Beijing", 39.9, 116.4), "bilibili.com" to p("Shanghai", 31.23, 121.47),
        "aliexpress.com" to p("Hangzhou", 30.27, 120.16), "alibaba.com" to p("Hangzhou", 30.27, 120.16),
        "naver.com" to p("Seongnam", 37.42, 127.13), "rakuten.co.jp" to p("Tokyo", 35.68, 139.69), "kakaku.com" to p("Tokyo", 35.68, 139.69),
        "duckduckgo.com" to p("Paoli", 40.04, -75.48), "bing.com" to p("Redmond", 47.67, -122.12),
        "notebookcheck.net" to p("Dresden", 51.05, 13.74), "gsmarena.com" to p("Sofia", 42.7, 23.32),
    )

    private val TLD = mapOf(
        "ru" to MOW, "su" to MOW, "by" to p("Minsk", 53.9, 27.56), "ua" to p("Kyiv", 50.45, 30.52), "kz" to p("Almaty", 43.24, 76.89),
        "de" to p("Berlin", 52.52, 13.4), "fr" to p("Paris", 48.86, 2.35), "uk" to p("London", 51.51, -0.13), "it" to p("Rome", 41.9, 12.5),
        "es" to p("Madrid", 40.42, -3.7), "pt" to p("Lisbon", 38.72, -9.14), "nl" to p("Amsterdam", 52.37, 4.9), "be" to p("Brussels", 50.85, 4.35),
        "ch" to p("Zurich", 47.37, 8.54), "at" to p("Vienna", 48.21, 16.37), "pl" to p("Warsaw", 52.23, 21.01), "cz" to p("Prague", 50.08, 14.44),
        "se" to p("Stockholm", 59.33, 18.07), "no" to p("Oslo", 59.91, 10.75), "fi" to p("Helsinki", 60.17, 24.94), "dk" to p("Copenhagen", 55.68, 12.57),
        "ie" to p("Dublin", 53.35, -6.26), "gr" to p("Athens", 37.98, 23.73), "tr" to p("Istanbul", 41.01, 28.98), "ro" to p("Bucharest", 44.43, 26.1),
        "hu" to p("Budapest", 47.5, 19.04), "bg" to p("Sofia", 42.7, 23.32), "rs" to p("Belgrade", 44.79, 20.45), "lt" to p("Vilnius", 54.69, 25.28),
        "lv" to p("Riga", 56.95, 24.11), "ee" to p("Tallinn", 59.44, 24.75), "il" to p("Tel Aviv", 32.09, 34.78), "ae" to p("Dubai", 25.2, 55.27),
        "in" to p("Mumbai", 19.08, 72.88), "cn" to p("Beijing", 39.9, 116.4), "jp" to p("Tokyo", 35.68, 139.69), "kr" to p("Seoul", 37.57, 126.98),
        "tw" to p("Taipei", 25.03, 121.57), "hk" to p("Hong Kong", 22.32, 114.17), "sg" to p("Singapore", 1.35, 103.82), "vn" to p("Hanoi", 21.03, 105.85),
        "th" to p("Bangkok", 13.76, 100.5), "id" to p("Jakarta", -6.21, 106.85), "my" to p("Kuala Lumpur", 3.14, 101.69), "ph" to p("Manila", 14.6, 120.98),
        "au" to p("Sydney", -33.87, 151.21), "nz" to p("Auckland", -36.85, 174.76), "ca" to p("Toronto", 43.65, -79.38), "us" to NY,
        "mx" to p("Mexico City", 19.43, -99.13), "br" to p("São Paulo", -23.55, -46.63), "ar" to p("Buenos Aires", -34.6, -58.38),
        "cl" to p("Santiago", -33.45, -70.67), "co" to p("Bogotá", 4.71, -74.07), "za" to p("Johannesburg", -26.2, 28.05),
        "eg" to p("Cairo", 30.04, 31.24), "ng" to p("Lagos", 6.52, 3.38), "ke" to p("Nairobi", -1.29, 36.82), "ir" to p("Tehran", 35.69, 51.39),
        "pk" to p("Karachi", 24.86, 67.0), "sa" to p("Riyadh", 24.71, 46.68), "is" to p("Reykjavík", 64.15, -21.94), "ge" to p("Tbilisi", 41.72, 44.79),
        "am" to p("Yerevan", 40.18, 44.51), "uz" to p("Tashkent", 41.3, 69.24), "edu" to p("Boston", 42.36, -71.06), "gov" to p("Washington", 38.9, -77.04),
    )
}
