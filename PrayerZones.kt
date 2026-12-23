package com.unwind.launcher

// JAKIM e-Solat zones. Area names follow the published zone list;
// town and coordinates are a representative place inside the zone,
// used only for the screensaver weather and its label. No device
// location is read. WLY01 keeps the old Seri Kembangan weather
// point so Azuan's TV behaves as before.
class PrayerZone(
    val state: String,
    val code: String,
    val areas: String,
    val town: String,
    val weatherPlace: String,
    val latitude: Double,
    val longitude: Double,
) {
    val shortLabel: String get() = "$town · $code"
}

private fun zone(
    state: String,
    code: String,
    areas: String,
    town: String,
    latitude: Double,
    longitude: Double,
    weatherPlace: String = town,
) = PrayerZone(state, code, areas, town, weatherPlace, latitude, longitude)

val PRAYER_ZONES: List<PrayerZone> = listOf(
    zone("Johor", "JHR01", "Pulau Aur dan Pulau Pemanggil", "Pulau Aur", 2.45, 104.52),
    zone("Johor", "JHR02", "Johor Bahru, Kota Tinggi, Mersing, Kulai", "Johor Bahru", 1.49, 103.74),
    zone("Johor", "JHR03", "Kluang, Pontian", "Kluang", 2.03, 103.32),
    zone("Johor", "JHR04", "Batu Pahat, Muar, Segamat, Gemas Johor, Tangkak", "Batu Pahat", 1.85, 102.93),
    zone("Kedah", "KDH01", "Kota Setar, Kubang Pasu, Pokok Sena (Daerah Kecil)", "Alor Setar", 6.12, 100.37),
    zone("Kedah", "KDH02", "Kuala Muda, Yan, Pendang", "Sungai Petani", 5.65, 100.49),
    zone("Kedah", "KDH03", "Padang Terap, Sik", "Sik", 5.82, 100.74),
    zone("Kedah", "KDH04", "Baling", "Baling", 5.68, 100.92),
    zone("Kedah", "KDH05", "Bandar Baharu, Kulim", "Kulim", 5.36, 100.56),
    zone("Kedah", "KDH06", "Langkawi", "Langkawi", 6.32, 99.85),
    zone("Kedah", "KDH07", "Puncak Gunung Jerai", "Gunung Jerai", 5.79, 100.43),
    zone("Kelantan", "KTN01", "Bachok, Kota Bharu, Machang, Pasir Mas, Pasir Puteh, Tanah Merah, Tumpat, Kuala Krai, Mukim Chiku", "Kota Bharu", 6.12, 102.24),
    zone("Kelantan", "KTN02", "Gua Musang (Daerah Galas Dan Bertam), Jeli, Jajahan Kecil Lojing", "Gua Musang", 4.88, 101.97),
    zone("Melaka", "MLK01", "Seluruh negeri Melaka", "Melaka", 2.19, 102.25),
    zone("Negeri Sembilan", "NGS01", "Tampin, Jempol", "Tampin", 2.47, 102.23),
    zone("Negeri Sembilan", "NGS02", "Jelebu, Kuala Pilah, Rembau", "Kuala Pilah", 2.74, 102.25),
    zone("Negeri Sembilan", "NGS03", "Port Dickson, Seremban", "Seremban", 2.73, 101.94),
    zone("Pahang", "PHG01", "Pulau Tioman", "Pulau Tioman", 2.79, 104.18),
    zone("Pahang", "PHG02", "Kuantan, Pekan, Muadzam Shah", "Kuantan", 3.81, 103.33),
    zone("Pahang", "PHG03", "Jerantut, Temerloh, Maran, Bera, Chenor, Jengka", "Temerloh", 3.45, 102.42),
    zone("Pahang", "PHG04", "Bentong, Lipis, Raub", "Raub", 3.79, 101.86),
    zone("Pahang", "PHG05", "Genting Sempah, Janda Baik, Bukit Tinggi", "Janda Baik", 3.32, 101.85),
    zone("Pahang", "PHG06", "Cameron Highlands, Genting Highlands, Bukit Fraser", "Cameron Highlands", 4.47, 101.38),
    zone("Pahang", "PHG07", "Zon Khas Daerah Rompin (Mukim Rompin, Mukim Endau, Mukim Pontian)", "Rompin", 2.81, 103.49),
    zone("Perak", "PRK01", "Tapah, Slim River, Tanjung Malim", "Tapah", 4.20, 101.26),
    zone("Perak", "PRK02", "Kuala Kangsar, Sg. Siput, Ipoh, Batu Gajah, Kampar", "Ipoh", 4.60, 101.09),
    zone("Perak", "PRK03", "Lenggong, Pengkalan Hulu, Grik", "Gerik", 5.43, 101.13),
    zone("Perak", "PRK04", "Temengor, Belum", "Temengor", 5.55, 101.35),
    zone("Perak", "PRK05", "Kg Gajah, Teluk Intan, Bagan Datuk, Seri Iskandar, Beruas, Parit, Lumut, Sitiawan, Pulau Pangkor", "Teluk Intan", 4.02, 101.02),
    zone("Perak", "PRK06", "Selama, Taiping, Bagan Serai, Parit Buntar", "Taiping", 4.85, 100.73),
    zone("Perak", "PRK07", "Bukit Larut", "Bukit Larut", 4.86, 100.79),
    zone("Perlis", "PLS01", "Seluruh negeri Perlis", "Kangar", 6.44, 100.20),
    zone("Pulau Pinang", "PNG01", "Seluruh negeri Pulau Pinang", "George Town", 5.41, 100.33),
    zone("Sabah", "SBH01", "Bahagian Sandakan (Timur), Bukit Garam, Semawang, Temanggong, Tambisan, Bandar Sandakan, Sukau", "Sandakan", 5.84, 118.12),
    zone("Sabah", "SBH02", "Beluran, Telupid, Pinangah, Terusan, Kuamut, Bahagian Sandakan (Barat)", "Beluran", 5.88, 117.56),
    zone("Sabah", "SBH03", "Lahad Datu, Silabukan, Kunak, Sahabat, Semporna, Tungku, Bahagian Tawau (Timur)", "Lahad Datu", 5.03, 118.33),
    zone("Sabah", "SBH04", "Bandar Tawau, Balong, Merotai, Kalabakan, Bahagian Tawau (Barat)", "Tawau", 4.24, 117.89),
    zone("Sabah", "SBH05", "Kudat, Kota Marudu, Pitas, Pulau Banggi, Bahagian Kudat", "Kudat", 6.89, 116.84),
    zone("Sabah", "SBH06", "Gunung Kinabalu", "Gunung Kinabalu", 6.07, 116.56),
    zone("Sabah", "SBH07", "Kota Kinabalu, Ranau, Kota Belud, Tuaran, Penampang, Papar, Putatan, Bahagian Pantai Barat", "Kota Kinabalu", 5.98, 116.07),
    zone("Sabah", "SBH08", "Pensiangan, Keningau, Tambunan, Nabawan, Bahagian Pendalaman (Atas)", "Keningau", 5.34, 116.16),
    zone("Sabah", "SBH09", "Beaufort, Kuala Penyu, Sipitang, Tenom, Long Pasia, Membakut, Weston, Bahagian Pendalaman (Bawah)", "Beaufort", 5.35, 115.75),
    zone("Sarawak", "SWK01", "Limbang, Lawas, Sundar, Trusan", "Limbang", 4.75, 115.01),
    zone("Sarawak", "SWK02", "Miri, Niah, Bekenu, Sibuti, Marudi", "Miri", 4.40, 113.99),
    zone("Sarawak", "SWK03", "Pandan, Belaga, Suai, Tatau, Sebauh, Bintulu", "Bintulu", 3.17, 113.04),
    zone("Sarawak", "SWK04", "Sibu, Mukah, Dalat, Song, Igan, Oya, Balingian, Kanowit, Kapit", "Sibu", 2.29, 111.83),
    zone("Sarawak", "SWK05", "Sarikei, Matu, Julau, Rajang, Daro, Bintangor, Belawai", "Sarikei", 2.13, 111.52),
    zone("Sarawak", "SWK06", "Lubok Antu, Sri Aman, Roban, Debak, Kabong, Lingga, Engkelili, Betong, Spaoh, Pusa, Saratok", "Sri Aman", 1.24, 111.47),
    zone("Sarawak", "SWK07", "Serian, Simunjan, Samarahan, Sebuyau, Meludam", "Samarahan", 1.46, 110.49),
    zone("Sarawak", "SWK08", "Kuching, Bau, Lundu, Sematan", "Kuching", 1.55, 110.36),
    zone("Sarawak", "SWK09", "Zon Khas (Kampung Patarikan)", "Kampung Patarikan", 4.86, 115.40),
    zone("Selangor", "SGR01", "Gombak, Petaling, Sepang, Hulu Langat, Hulu Selangor, Shah Alam", "Shah Alam", 3.07, 101.52),
    zone("Selangor", "SGR02", "Kuala Selangor, Sabak Bernam", "Kuala Selangor", 3.34, 101.25),
    zone("Selangor", "SGR03", "Klang, Kuala Langat", "Klang", 3.04, 101.45),
    zone("Terengganu", "TRG01", "Kuala Terengganu, Marang, Kuala Nerus", "Kuala Terengganu", 5.33, 103.14),
    zone("Terengganu", "TRG02", "Besut, Setiu", "Besut", 5.74, 102.50),
    zone("Terengganu", "TRG03", "Hulu Terengganu", "Kuala Berang", 5.07, 103.01),
    zone("Terengganu", "TRG04", "Dungun, Kemaman", "Dungun", 4.76, 103.42),
    zone(
        "Wilayah Persekutuan", "WLY01", "Kuala Lumpur, Putrajaya", "Putrajaya",
        3.02, 101.70, weatherPlace = "Seri Kembangan",
    ),
    zone("Wilayah Persekutuan", "WLY02", "Labuan", "Labuan", 5.28, 115.24),
)

val PRAYER_STATES: List<String> = PRAYER_ZONES.map { it.state }.distinct()

fun prayerZone(code: String?): PrayerZone =
    PRAYER_ZONES.firstOrNull { it.code == code } ?: PRAYER_ZONES.first { it.code == "WLY01" }

fun zonesForState(state: String): List<PrayerZone> = PRAYER_ZONES.filter { it.state == state }
