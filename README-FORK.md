# Unwind Launcher, fork dengan waktu solat dan berita

Fork dari The Unwind Launcher v2.1 oleh hazir6677 (lesen MIT). Semua
tingkah laku Unwind yang asal dikekalkan; fork ini hanya menambah tiga
ciri dalam Home, dibina terus dalam launcher, bukan sebagai overlay
atau app kedua.

## Ciri baharu

- Kad waktu solat di Home, kanan atas, sejajar dengan top pill. Waktu
  dari JAKIM zon WLY01 Putrajaya, 5 waktu fardhu sahaja, solat
  seterusnya ditanda dengan pill warna accent wallpaper. Tiada ikon jam.
  Waktu dalam format 12 jam tanpa sifar depan ("5:48 AM", "1:00 PM").
  Sebelah PUTRAJAYA, dijajar kanan, ada tarikh Hijrah rasmi JAKIM
  ("1 Jamadilakhir 1448H", bold, gaya teks sama dengan lokasi) dari
  medan "hijri" dalam API e-solat yang sama; disembunyi bila data
  tiada, supaya tarikh yang salah tidak pernah dipapar. Ada garis
  pemisah nipis di bawah baris lokasi, seperti dalam gambar rujukan.
- Ticker berita di bawah baris app. Label "BREAKING NEWS  |  " kekal
  statik di kiri (bold), hanya headline sahaja yang bergerak
  kanan-ke-kiri pada 35 dp/s dan loop tanpa putus. 20 headline dari
  Berita Harian, Utusan, CNN (melalui Google News) dan Al Jazeera.
- Tarikh dan cuti di sebelah teks greeting: "Good morning |
  November 11, 2026 • Wednesday", ditambah " | Christmas" bila hari
  itu cuti atau perayaan di Malaysia (dari kalendar awam Google
  "Holidays in Malaysia", nama seperti yang kalendar beri). Tarikh
  guna Text yang sama dengan greeting, jadi warna dan font sama
  dengan greeting. Tiada cuti = tarikh sahaja.
- Banner solat 30 saat atas sebarang app bila masuk waktu fardhu, sekali
  setiap solat setiap hari, 5 fardhu sahaja. Teks: "Sekarang sudah masuk
  waktu solat fardhu _____. Solatlah sebelum anda disolatkan!"
  Bar 350dp di tengah atas (tidak bertindih dengan top pill), dengan
  rupa glass Unwind: warna tint wallpaper semasa dan gaya glass semasa
  (Normal/Frost/Liquid) dibaca dari setting Unwind setiap kali banner
  muncul, jadi tukar wallpaper atau glass akan tukar warna banner juga.
  Log tag UnwindBanner ("banner shown for X" / "banner hidden"), supaya
  logcat boleh bezakan banner fork dengan banner Glass TV.
- Screensaver (DreamService, design v5 yang diluluskan): gambar Bing
  harian yang sama seperti Home, di-blur dan digelapkan (frosted, tidak
  sharp), semua di tengah — tarikh + Hijri, jam besar nipis (Inter
  Light), AM/PM huruf besar warna accent, cuaca Seri Kembangan
  (Open-Meteo), kalendar bulan semasa (hari ini warna accent), dan 5
  waktu solat JAKIM dengan solat seterusnya Bold dalam warna accent.
  Semua widget beralih beberapa piksel ke arah rawak setiap 1 minit
  untuk elak screen burn-in. Font Inter dibundel dalam app
  (res/font/inter_*.ttf). UI dream guna View biasa, bukan Compose —
  dream tiada Activity, jadi ComposeView perlukan lifecycle owner
  yang perlu dipasang sendiri, dan ViewTreeLifecycleOwner tidak
  dapat di-resolve dalam build CI walaupun lifecycle-runtime
  dipin secara eksplisit (3 build gagal). Pilih dalam Settings →
  Device Preferences → Screen saver selepas install.
- Kad dan ticker guna glass dan warna wallpaper Unwind sendiri, jadi
  tukar wallpaper atau glass style dalam Preferences akan tukar warna
  mereka secara automatik. Tiada setting warna berasingan.
- Preferences ada seksyen "Waktu solat": toggle kad, toggle ticker, dan
  butang "Benarkan banner solat" (hanya muncul bila overlay belum
  dibenarkan).
- Preferences ada seksyen "Backup & restore" selepas "Waktu solat".
  Export simpan favourites serta susunannya, sumber wallpaper, glass,
  theme, icon style, kad solat, ticker, ayat Greetings dan tetapan
  Home/dock berkaitan dalam satu fail zip di folder Downloads TV.
  Restore guna pemilih fail (boleh capai Downloads dan USB), sahkan fail
  dahulu, dan tunjuk amaran dengan fokus awal pada Cancel sebelum
  sebarang tetapan diganti.
- Bar atas Home tiada cip akaun Google. Permission GET_ACCOUNTS dan
  READ_CONTACTS dibuang, dan android:allowBackup ditetapkan false.
- Bila IconStyle Themed, tile yang tidak fokus kekal themed; tile yang
  fokus tunjuk ikon asal penuh warna. Bila IconStyle Original, semua
  tile kekal asal seperti dahulu.
- Tahan OK pada app di Home membuka menu kaca frosted: Move, Remove
  from Home, App info dan Uninstall (merah lembut, terasing di bawah).
  Fokus awal pada Move, jadi tertahan OK dan tertekan OK sekali lagi
  hanya masuk mod alih. Dalam mod alih, tile terangkat dengan gelang
  aksen dan slot pendaratan putus-putus; ◀ ▶ alih, OK letak, Back
  batal dan susunan asal kembali. Susunan baharu disimpan dan masuk
  dalam backup Fasa 1. Menu yang sama ada di All apps dan Search
  (Add to Home bila belum favourite, tiada Move di sana). Dalam
  folder, tahan OK kekal membuka dialog pindah folder seperti dahulu.
  Uninstall ada dialog sahkan sendiri (fokus awal Cancel) sebelum
  skrin uninstall Android; permission REQUEST_DELETE_PACKAGES
  ditambah untuk itu.
- Ikon asal kini penuh satu tile (full-bleed) dan dipotong ikut bentuk
  tile bila artwork ikon sampai ke tepi frame; ikon transparent atau
  logo yang rapat ke tepi kekal contained supaya tidak terpotong.
  Aset ikon density tertinggi diambil (xxxhdpi bila ada), adaptive
  icon dirender dengan crop viewport yang betul, dan bitmap ikon
  dicache pada 256px supaya tajam selepas panel 4K upscale UI 1080p.
  Rim glass dan gelang fokus dilukis semula di atas ikon. Tile mini
  dalam kad folder tidak berubah.
- Kunci sifir (times-table lock) dalam Preferences, default off.
  Parents hidupkan, set PIN 4 digit dan pilih app berkunci (badge
  mangga kecil pada tile). Buka app berkunci dari Home, All apps,
  Search atau folder akan tanya 10 soalan sifir rawak 2 hingga 12;
  lulus sekurang-kurangnya 8 betul, kurang dari itu mula semula
  dengan set baharu. Tiada timer soalan dan tiada had percubaan.
  Jawapan boleh ditaip dengan kekunci nombor remote atau pad nombor
  atas skrin. Parents langkau dengan PIN; digit PIN tidak dipaparkan
  langsung semasa ditaip, hanya titik yang terisi. PIN disimpan
  sebagai hash bersalt (PBKDF2), tukar PIN perlu PIN semasa, dan PIN
  atau hashnya tidak masuk backup. Jika PIN terlupa, tiada kod
  rahsia: clear data app Unwind dalam tetapan Android dengan akses
  fizikal pada TV, kemudian set PIN baharu (backup boleh pulihkan
  favourites dan tetapan, bukan PIN).
- Interval kunci semula boleh dipilih dalam Preferences: Off, 15,
  30, 45 atau 60 minit (lalai 30), setiap sesi app berkunci
  berasingan. Timer hanya berjalan semasa app itu di depan; balik
  ke Unwind menghentikannya sementara dan baki masa sambung pada
  buka semula hari yang sama. Banner lembut muncul 1 minit sebelum
  tamat, kemudian lapisan sifir muncul atas app itu: 10 soalan
  baharu untuk interval seterusnya, PIN parents langkau dan mula
  interval baharu. Tekan Home atau Back masa kunci semula tidak
  reset interval; app kekal berkunci dan soalan ditanya pada buka
  semula. Sesi tidak dibawa merentas malam, tidur TV, reboot atau
  app yang di-force-stop. Senarai app berkunci dan tetapan kunci
  masuk backup Fasa 1; PIN tidak. Tiada servis atau thread baharu:
  timer guna Handler dalam servis banner solat sedia ada, dan
  lapisan soalan hanya wujud semasa ditunjuk.
- Statistik sifir: setiap set soalan yang siap dan setiap langkauan
  PIN parents direkod sekali di hujung sesi (skor, ketepatan setiap
  sifir 2 hingga 12, app, masa, flag bypass). Rekod terperinci
  disimpan 90 hari terakhir (had 500 rekod); jumlah bintang, skor
  terbaik dan hari lulus disimpan sebagai agregat kecil supaya
  bintang anak tidak susut bila rekod lama dibuang. Parents tengok
  statistik di Preferences > Times-table lock > Statistics selepas
  PIN: sesi hari ini dan minggu ini, skor purata, kadar lulus,
  streak, sifir yang perlu latihan (hanya selepas minimum 10
  percubaan) dan sesi terkini dengan tag Pass / Try again / Bypass.
  Anak nampak skrin My stars sekejap selepas lulus: jumlah bintang
  (satu bintang setiap jawapan betul dalam set lulus, tidak ditolak
  bila gagal), bintang hari ini, streak, skor terbaik, purata dan
  milestone seterusnya. Streak ialah hari berturut-turut dengan
  sekurang-kurangnya satu lulus anak; bypass PIN tidak mengira.
  Reset statistik dilindungi PIN dengan pengesahan. Statistik masuk
  backup Fasa 1 supaya bintang kekal bila tukar TV; PIN dan hashnya
  tetap tidak masuk backup.

- Enjin Liquid Glass baharu dalam slot Liquid yang sama, jadi pilihan
  Liquid sedia ada dan backup lama terus kekal. Normal kekal lalai
  untuk pengguna baharu dan Frost tidak berubah. Liquid kini jernih
  dengan biasan tepi, rim specular halus, tiada outline terang, dan
  bayang lembut. Setiap panel menyampel wallpaper di belakangnya
  sendiri: teks dan ikon bertukar terang atau gelap mengikut latar
  panel itu, dengan lapisan penenang yang diselesaikan daripada
  kontras yang diperlukan, jadi kad solat dan ticker kekal boleh
  dibaca atas wallpaper Bing yang cerah. Mod malam memaksa ink terang
  semula bila skrin dimalapkan. Panel dilukis dengan tiga jalur
  biasan dan shader yang dicache; backdrop dibuat sekali di latar
  belakang daripada satu salinan kerja kecil, dan panel yang bergerak
  tidak menyampel semula sampai ia berhenti, jadi D-pad dan scroll
  tidak membayar kos analisis setiap frame. Nama gaya dalam backup
  kekal Liquid/Normal/Frost; nama upstream Clear/Tinted/Frosted juga
  diterima semasa restore dan dipetakan ke gaya yang sama.

## Cara build (GitHub Actions)

Fork ini tidak boleh dibina di komputer biasa tanpa Android SDK penuh.
Build jalan di GitHub Actions melalui `.github/workflows/build.yml`:

1. Cipta repo GitHub baharu dan push semua fail fork ini.
2. Build bermula automatik pada setiap push (atau dari tab Actions,
   "Run workflow").
3. Muat turun APK release sahaja dari Artifacts: `app-release.apk`.
   Workflow tidak lagi bina atau edar APK debug.
4. Pilihan: tetapkan GitHub Secrets `UNWIND_KEYSTORE_B64`,
   `UNWIND_KEYSTORE_PASSWORD`, `UNWIND_KEY_ALIAS` dan
   `UNWIND_KEY_PASSWORD` supaya build seterusnya boleh install atas
   build lama tanpa uninstall. Tanpa secret ini, setiap build guna key
   debug sementara.

## Cara pasang

1. Uninstall Unwind v2.1 asal dahulu, kerana APK fork ditandatangan
   dengan key berbeza dan Android tidak benarkan update atas key lain.
2. Setting semasa akan hilang: wallpaper, glass style dan favourites
   perlu dipilih semula selepas pasang.
3. Pasang APK fork (sideload melalui ADB atau USB).
4. Pilih Unwind sebagai Home. Benarkan overlay untuk banner solat bila
   diminta, sama ada dari Preferences (seksyen "Waktu solat") atau
   tetapan sistem.
5. Version: 2.2, versionCode 100 + nombor build GitHub.

## Fail baharu dan diubah

- `Prayer.kt`: fetch dan cache waktu solat JAKIM, format 12 jam,
  kira solat seterusnya.
- `News.kt`: fetch dan cache 4 sumber RSS, parse dengan XmlPullParser.
- `Holidays.kt`: fetch dan cache kalendar cuti Malaysia (ICS awam
  Google), format tarikh English "MMMM d, yyyy • EEEE" + " | cuti".
- `PrayerBannerService.kt`: foreground service dan banner overlay
  30 saat.
- `BootReceiver.kt`: mula servis banner selepas reboot.
- `MainActivity.kt`: mula servis banner, muat data solat dan berita,
  hantar ke HomeContent.
- `Backup.kt`: export/restore satu fail dan dialog amaran restore.
- `AppMenu.kt`: menu tahan OK (kaca frosted), dialog sahkan
  uninstall, dan bar petunjuk mod alih.
- `AppData.kt`: aset ikon density tertinggi, crop viewport adaptive
  icon, cache ikon 256px, pengesanan full-bleed, helper App info dan
  uninstall.
- `Screens.kt`: kad solat dan ticker dalam HomeContent, seksyen
  "Waktu solat" dan "Backup & restore" dalam Preferences.
- `Components.kt`: Tile hantar status fokus kepada content; tile fokus
  tunjuk ikon asal bila IconStyle Themed.
- `Model.kt`: setting `showPrayer` dan `showTicker` (default true).
- `NightMode.kt`: mod malam lepas Isyak hingga Subuh ikut waktu solat
  JAKIM WLY01, tiga tahap malap Soft/Standard/Deep (Standard lalai),
  peralihan perlahan 4 saat, override "Keep bright tonight" untuk satu
  malam sahaja, screensaver ikut malap, banner solat kekal terang.
  Default off; hidupkan di Preferences > Night mode. Setting mod malam
  dan tahapnya masuk backup Fasa 1, override malam ini tidak.
- `LockStats.kt`: rekod dan agregat statistik sifir, skrin
  statistik parents dan reset dilindungi PIN.
- `TimesTableLock.kt`: kunci sifir, PIN parents hash bersalt dengan
  digit tersembunyi, sesi interval setiap app, dialog soalan/PIN,
  pemilih app berkunci dan aktiviti lapisan kunci semula atas app.
  `PrayerBannerService.kt` turut pegang callback timer interval dan
  banner amaran 1 minit, jadi tiada servis baharu.
- `Glass.kt`: backdrop Normal/Frost/Liquid dari satu salinan kerja
  wallpaper, scrim launcher dibakar ke dalam salinan Liquid, dan
  shader backdrop yang dicache supaya lukisan panel tidak membuat
  objek baharu setiap frame.
- `LiquidGlass.kt`: enjin Liquid baharu, biasan tiga jalur, rim
  specular, bayang lembut, ink adaptif setiap panel, dan wrapper
  GlassBox/GlassColumn/GlassRow yang dipakai semua permukaan kaca.
- `AndroidManifest.xml`: permission overlay, foreground service dan
  boot, daftar servis dan receiver.
- `.github/workflows/build.yml`: bina dan edar APK release sahaja.

## Had yang diketahui

- Build belum disahkan oleh compiler di sini; semakan manual sahaja
  dibuat (lihat laporan). Build pertama di GitHub Actions adalah
  pengesahan sebenar.
- Dalam layout Stacked dengan banyak favourite, baris app atas boleh
  meluncur di bawah kad solat. Layout Endless (default) tidak terjejas.
- Banner solat tidak muncul bila TV tidur, dan waktu yang terlepas
  semasa tidur tidak ditunjuk lewat.
- Ikon yang hanya sediakan aset resolusi kecil tetap tidak boleh jadi
  lebih tajam daripada sumbernya; full-bleed dan cache 256px hanya
  elakkan launcher sendiri melembutkan lagi ikon itu.
- Ink adaptif Liquid dinilai dari wallpaper launcher. Panel atas app
  lain (kunci sifir, banner) tidak boleh menyampel app di belakangnya,
  jadi panel itu kekal lebih gelap dan banner kekal bertint cukup
  untuk teks putihnya.
- Kunci sifir hanya menyekat pembukaan melalui launcher Unwind.
  Recent apps, notifikasi, arahan suara, app lain yang membuka app
  berkunci dan launcher lain tidak disekat sepenuhnya. Launcher juga
  tidak boleh pause video app lain: masa interval tamat lapisan
  sifir menutup skrin, tetapi video di belakang mungkin terus
  bermain sampai lulus atau PIN parents dimasukkan. YouTube Kids
  ialah profil dalam app YouTube yang sama, jadi ia tidak boleh
  dikecualikan berasingan; parent code YouTube sendiri yang jaga
  pertukaran profil.
