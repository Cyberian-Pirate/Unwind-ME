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
