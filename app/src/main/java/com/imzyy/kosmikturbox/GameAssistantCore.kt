package com.imzyy.kosmikturbox

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

data class GameGuidePage(
    val title: String,
    val extract: String,
    val source: String,
    val pageUrl: String = "",
    val imageUrl: String = ""
)

data class GameCoachTip(
    val title: String,
    val detail: String
)

/** General-purpose game guidance with clear genre fallbacks and an in-app wiki lookup. */
object UniversalGameAssistant {
    private const val USER_AGENT = "KosmikTurboX/1.5.44 (Android; com.imzyy.kosmikturbox)"
    private val main = Handler(Looper.getMainLooper())

    fun genre(gameName: String, packageName: String = ""): String {
        val key = (gameName + " " + packageName).lowercase(Locale.ROOT)
        return when {
            listOf("mobile legends", "mlbb", "wild rift", "league of legends", "dota", "arena of valor", "pokemon unite", "honor of kings", "brawl stars").any { key.contains(it) } -> "MOBA"
            listOf("free fire", "pubg", "call of duty", "cod mobile", "codm", "warzone", "blood strike", "delta force", "valorant", "fortnite", "apex", "critical ops", "standoff", "combat master", "battle royale").any { key.contains(it) } -> "SHOOTER"
            listOf("resident evil", "silent hill", "horror", "phasmophobia", "dead by daylight", "identity v", "granny", "poppy playtime", "five nights at freddy", "fnaf").any { key.contains(it) } -> "HORROR / SURVIVAL"
            listOf("minecraft", "terraria", "ark", "valheim", "don't starve", "dont starve", "survival", "subnautica", "raft", "palworld", "the forest", "green hell").any { key.contains(it) } -> "SURVIVAL / SANDBOX"
            listOf("genshin", "honkai", "wuthering", "rpg", "role playing", "final fantasy", "zenless", "tower of fantasy", "diablo immortal", "dragon raja", "reverse 1999", "octopath", "solo leveling").any { key.contains(it) } -> "RPG / ADVENTURE"
            listOf("asphalt", "racing", "carx", "need for speed", "forza", "grid autosport", "real racing", "traffic rider", "hill climb", "racing master").any { key.contains(it) } -> "RACING"
            listOf("fifa", "efootball", "fc mobile", "dream league", "football", "soccer", "nba", "basketball", "cricket", "tennis clash").any { key.contains(it) } -> "SPORTS"
            listOf("clash of clans", "clash royale", "chess", "civilization", "strategy", "tower defense", "age of empires", "rise of kingdoms").any { key.contains(it) } -> "STRATEGY"
            listOf("roblox", "stumble guys", "fall guys", "party", "among us").any { key.contains(it) } -> "CASUAL / PARTY"
            listOf("sims", "stardew", "simulation", "simulator", "farming simulator", "bus simulator", "city builder", "planet coaster", "house flipper", "cooking simulator").any { key.contains(it) } -> "SIMULATION"
            listOf("osu", "geometry dash", "guitar hero", "just dance", "rhythm", "beat saber").any { key.contains(it) } -> "RHYTHM"
            listOf("hollow knight", "celeste", "super mario", "sonic", "platformer", "metroidvania").any { key.contains(it) } -> "PLATFORMER"
            listOf("street fighter", "tekken", "mortal kombat", "brawlhalla", "fighting").any { key.contains(it) } -> "FIGHTING"
            listOf("portal", "monument valley", "the room", "brain out", "sudoku", "wordle", "puzzle").any { key.contains(it) } -> "PUZZLE"
            else -> "GENERAL GAME"
        }
    }

    /** Contextual search chips for the detected title. The selected text is combined with the exact game name. */
    fun topicSuggestions(gameName: String, packageName: String = ""): List<String> {
        val key = (gameName + " " + packageName).lowercase(Locale.ROOT)
        if ("minecraft" in key || "pojav" in key || "zalith" in key) {
            return if (listOf("bedrock", "minecraftpe", "mojang").any { key.contains(it) })
                listOf("Bedrock survival house build", "crafting recipes and resource counts", "villager trading guide", "biome and resource locations", "Bedrock addon compatibility", "Bedrock controls tutorial")
            else listOf("Java survival house build", "crafting recipes and resource counts", "villager trading guide", "biome and ore locations", "Java mods and shader compatibility", "redstone build tutorial")
        }
        if ("mobile legends" in key || "mlbb" in key || "mobile.legends" in key)
            return listOf("hero build and emblem", "hero counter and matchup", "lane rotation and objectives", "skill combo tutorial", "team draft and composition", "patch guide")
        if ("free fire" in key || "freefire" in key)
            return listOf("character skill combination", "pet synergy guide", "loadout and item tips", "map loot and rotation", "HUD and sensitivity setup", "rank strategy")
        if ("genshin" in key)
            return listOf("character build guide", "artifact sets", "weapon and team composition", "quest walkthrough", "boss and upgrade materials", "region collectibles")
        return when (genre(gameName, packageName)) {
        "MOBA" -> listOf("hero / karakter terbaik", "item build dan emblem", "counter dan matchup", "rotasi lane dan objektif", "combo skill", "draft tim")
        "SHOOTER" -> listOf("karakter dan kemampuan", "loadout dan attachment", "map dan lokasi loot", "mode dan objektif", "kontrol dan HUD", "tips pemula")
        "RPG / ADVENTURE" -> listOf("karakter dan rekomendasi build", "equipment dan item", "quest utama dan sampingan", "boss dan strategi", "material upgrade", "komposisi tim")
        "SURVIVAL / SANDBOX" -> listOf("panduan pemula", "resep crafting", "resource dan lokasi", "build rumah / base", "boss dan progres", "addon dan resource pack")
        "RACING" -> listOf("kendaraan terbaik", "setup dan tuning", "lintasan dan racing line", "upgrade kendaraan", "mode dan objektif", "tips pemula")
        "SPORTS" -> listOf("formasi dan taktik", "pemain / karakter", "skill move dan kontrol", "mode dan objektif", "upgrade tim", "tips pemula")
        "STRATEGY" -> listOf("build order", "unit dan komposisi", "resource dan ekonomi", "counter strategi", "peta dan objektif", "tips pemula")
        "SIMULATION" -> listOf("panduan sistem game", "resep dan resource", "build / tata letak", "quest dan target", "upgrade dan ekonomi", "tips pemula")
        "RHYTHM" -> listOf("daftar lagu dan chart", "kalibrasi timing", "mekanik dan kontrol", "mode dan tingkat kesulitan", "unlock konten", "tips latihan")
        "PLATFORMER" -> listOf("karakter dan kemampuan", "peta dan area rahasia", "quest dan collectible", "boss guide", "upgrade dan item", "tips pemula")
        "FIGHTING" -> listOf("karakter dan move list", "combo dan timing", "matchup karakter", "mode dan tantangan", "kontrol dan latihan", "tips pemula")
        "PUZZLE" -> listOf("solusi level", "mekanik dan aturan", "petunjuk puzzle", "item dan interaksi", "rahasia dan collectible", "tips pemula")
        "HORROR / SURVIVAL" -> listOf("walkthrough dan tujuan", "peta dan lokasi item", "quest dan puzzle", "karakter dan kemampuan", "upgrade dan resource", "tips bertahan")
        else -> listOf("karakter dan kelas", "item dan equipment", "quest dan misi", "build dan strategi", "map dan lokasi", "resource dan tutorial")
        }
    }

    fun tips(gameName: String, packageName: String = ""): List<GameCoachTip> = when (genre(gameName, packageName)) {
        "MOBA" -> listOf(
            GameCoachTip("Pahami peran", "Pilih satu role utama dan pelajari tugasnya: menjaga lane, membantu objektif, membuka team fight, atau melindungi damage dealer."),
            GameCoachTip("Lihat minimap", "Biasakan melirik minimap sebelum maju. Perhatikan posisi lawan yang hilang dan beri sinyal saat area tidak aman."),
            GameCoachTip("Prioritaskan objektif", "Jangan mengejar eliminasi tanpa tujuan. Sesuaikan rotasi dengan tower, monster objektif, wave, dan kondisi tim."),
            GameCoachTip("Sesuaikan build", "Bangun item berdasarkan komposisi lawan dan kondisi pertandingan; rekomendasi populer bukan aturan mutlak.")
        )
        "SHOOTER" -> listOf(
            GameCoachTip("Atur kontrol", "Pilih layout tombol yang mudah dijangkau, lalu ubah satu pengaturan pada satu waktu agar hasilnya bisa dibandingkan."),
            GameCoachTip("Gunakan cover", "Pindah antar perlindungan, hindari berdiri lama di area terbuka, dan cek arah aman sebelum melakukan rotasi."),
            GameCoachTip("Kenali peta", "Pelajari jalur rotasi, area objektif, dan lokasi perlindungan dari mode latihan atau pertandingan kasual."),
            GameCoachTip("Latihan konsisten", "Gunakan latihan bawaan game untuk membiasakan kontrol dan sensitivitas; simpan preset yang terasa nyaman.")
        )
        "SURVIVAL / SANDBOX" -> listOf(
            GameCoachTip("Mulai dari kebutuhan dasar", "Amankan tempat berlindung, sumber makanan, alat dasar, dan titik penyimpanan sebelum menjelajah lebih jauh."),
            GameCoachTip("Buat daftar resource", "Catat bahan yang dibutuhkan untuk crafting atau bangunan, lalu kumpulkan per kelompok agar perjalanan lebih efisien."),
            GameCoachTip("Tingkatkan perlengkapan", "Periksa resep, meja crafting, dan progres teknologi untuk mengetahui alat berikutnya yang paling berguna."),
            GameCoachTip("Simpan progres", "Gunakan tempat tidur, checkpoint, atau sistem penyimpanan game sebelum memasuki area yang belum dikenal.")
        )
        "RPG / ADVENTURE" -> listOf(
            GameCoachTip("Bangun sinergi", "Pilih kemampuan yang saling mendukung, bukan hanya menaikkan satu statistik. Perhatikan peran tiap anggota tim."),
            GameCoachTip("Kelola resource", "Simpan material langka untuk peningkatan penting dan selesaikan misi sampingan yang memberi progres relevan."),
            GameCoachTip("Baca pola musuh", "Amati pola serangan dan jeda lawan; gunakan waktu aman untuk menyerang, memulihkan, atau mengubah posisi."),
            GameCoachTip("Periksa progres", "Tinjau jurnal misi, peta, dan kebutuhan level sebelum melanjutkan area dengan tingkat kesulitan lebih tinggi.")
        )
        "RACING" -> listOf(
            GameCoachTip("Jaga racing line", "Ambil jalur tikungan yang halus dan hindari koreksi setir berulang yang membuang kecepatan."),
            GameCoachTip("Atur pengereman", "Kurangi kecepatan sebelum tikungan, lalu percepat bertahap saat kendaraan mulai lurus."),
            GameCoachTip("Sesuaikan kendaraan", "Ubah satu bagian setup pada satu waktu dan uji di lintasan yang sama agar perbedaannya terasa."),
            GameCoachTip("Pelajari lintasan", "Kenali titik pengereman, tikungan sempit, dan jalur alternatif melalui mode latihan.")
        )
        "SPORTS" -> listOf(
            GameCoachTip("Pahami formasi", "Pilih formasi sesuai gaya bermain dan kekuatan pemain; seimbangkan pertahanan, transisi, dan serangan."),
            GameCoachTip("Atur tempo", "Jangan selalu menekan tombol aksi. Gunakan umpan, posisi, dan ruang agar keputusan lebih terarah."),
            GameCoachTip("Kenali kontrol", "Latih kontrol dasar dan kombinasi gerakan di mode latihan sebelum mencoba teknik lanjutan."),
            GameCoachTip("Evaluasi pertandingan", "Lihat statistik dan momen kehilangan penguasaan untuk menentukan bagian permainan yang perlu diperbaiki.")
        )
        "STRATEGY" -> listOf(
            GameCoachTip("Rencanakan ekonomi", "Jaga keseimbangan antara pengumpulan resource, pengembangan, dan pertahanan."),
            GameCoachTip("Amankan posisi", "Perhatikan jalur masuk, jarak antarunit, dan titik penting sebelum memperluas wilayah."),
            GameCoachTip("Adaptasi strategi", "Ubah rencana berdasarkan kondisi lawan dan tujuan mode, bukan menjalankan urutan yang sama di semua pertandingan."),
            GameCoachTip("Pelajari replay", "Tinjau keputusan awal dan penggunaan resource untuk menemukan perbaikan yang paling berdampak.")
        )
        "CASUAL / PARTY" -> listOf(
            GameCoachTip("Pelajari tujuan ronde", "Periksa aturan dan kondisi menang setiap mode karena strategi dapat berubah antar ronde."),
            GameCoachTip("Gunakan latihan", "Kenali fisika gerak, timing, dan interaksi objek pada mode latihan atau ronde awal."),
            GameCoachTip("Kelola risiko", "Pilih jalur yang stabil saat membawa progres penting dan simpan gerakan berisiko untuk momen yang tepat."),
            GameCoachTip("Main bersama tim", "Gunakan komunikasi singkat dan fokus pada tujuan ronde agar gerakan tim tidak saling mengganggu.")
        )
        "SIMULATION" -> listOf(
            GameCoachTip("Kenali sistem simulasi", "Periksa tutorial, kebutuhan unit, siklus waktu, dan indikator ekonomi sebelum memperluas aktivitas."),
            GameCoachTip("Atur prioritas", "Kerjakan kebutuhan yang menghambat progres terlebih dahulu, lalu rencanakan ekspansi bertahap."),
            GameCoachTip("Pantau sumber daya", "Jaga stok bahan, energi, uang dalam game, dan ruang penyimpanan agar sistem tetap berjalan."),
            GameCoachTip("Uji perubahan", "Ubah satu pengaturan atau bagian tata letak dalam satu waktu agar dampaknya mudah dievaluasi.")
        )
        "RHYTHM" -> listOf(
            GameCoachTip("Pilih tingkat yang sesuai", "Mulai dari tingkat yang nyaman, lalu naikkan kesulitan setelah pola lagu terasa konsisten."),
            GameCoachTip("Kalibrasi timing", "Gunakan fitur kalibrasi audio/visual jika tersedia dan sesuaikan dengan perangkat serta earphone."),
            GameCoachTip("Jaga ritme", "Fokus membaca pola berikutnya, bukan hanya mengejar skor pada satu bagian lagu."),
            GameCoachTip("Atur sesi latihan", "Ulangi bagian yang sulit dan beri jeda agar fokus tetap terjaga.")
        )
        "PLATFORMER" -> listOf(
            GameCoachTip("Pelajari gerakan", "Coba jarak lompatan, momentum, dan kontrol udara di area aman sebelum melewati rintangan."),
            GameCoachTip("Perhatikan checkpoint", "Gunakan checkpoint sebagai titik belajar dan amati pola rintangan sebelum bergerak."),
            GameCoachTip("Atur timing", "Lakukan gerakan setelah membaca pola platform, bukan dengan menekan semua tombol sekaligus."),
            GameCoachTip("Eksplorasi jalur", "Periksa area samping dan objek interaktif untuk menemukan jalur alternatif atau koleksi.")
        )
        "FIGHTING" -> listOf(
            GameCoachTip("Pelajari command list", "Mulai dari gerakan dasar, serangan aman, dan cara bertahan yang dijelaskan di menu latihan."),
            GameCoachTip("Amati jarak", "Perhatikan jangkauan serangan dan posisi karakter agar tidak menggunakan gerakan dari jarak yang keliru."),
            GameCoachTip("Latih satu kombinasi", "Pelajari satu rangkaian kontrol pada mode latihan sebelum mencoba variasi yang lebih panjang."),
            GameCoachTip("Tinjau pertandingan", "Perhatikan momen ketika giliran permainan berubah dan cari keputusan yang bisa diperbaiki.")
        )
        "PUZZLE" -> listOf(
            GameCoachTip("Pahami aturan", "Baca aturan dan kondisi penyelesaian sebelum mencoba kombinasi secara acak."),
            GameCoachTip("Pecah jadi langkah kecil", "Identifikasi tujuan antara, lalu selesaikan satu bagian teka-teki dalam satu waktu."),
            GameCoachTip("Gunakan petunjuk", "Catat pola yang sudah dicoba agar tidak mengulang langkah yang sama tanpa informasi baru."),
            GameCoachTip("Periksa kembali", "Saat solusi terasa buntu, tinjau ulang batasan dan objek yang belum digunakan.")
        )
        "HORROR / SURVIVAL" -> listOf(
            GameCoachTip("Periksa lingkungan", "Baca petunjuk, peta, suara lingkungan, dan objek interaktif untuk memahami tujuan area."),
            GameCoachTip("Kelola inventori", "Simpan item penting dan periksa kebutuhan misi sebelum berpindah area."),
            GameCoachTip("Gunakan checkpoint", "Simpan progres sesuai mekanisme game sebelum mencoba bagian yang belum dipahami."),
            GameCoachTip("Ikuti objektif", "Gunakan jurnal atau penanda misi untuk mengetahui langkah berikutnya tanpa menebak-nebak.")
        )
        else -> listOf(
            GameCoachTip("Kenali tujuan utama", "Baca tutorial dan objektif aktif. Pahami apa yang membuat progres bertambah sebelum menghabiskan resource."),
            GameCoachTip("Pelajari kontrol", "Uji tombol utama di area aman atau mode latihan dan sesuaikan layout agar tidak menutupi pandangan."),
            GameCoachTip("Kelola progres", "Periksa misi, inventori, peningkatan, serta checkpoint secara berkala."),
            GameCoachTip("Gunakan sumber tepercaya", "Cari panduan berdasarkan nama game, mode, karakter, map, atau misi. Pastikan versi dan tanggal panduan masih sesuai.")
        )
    }

    /** Searches a game's community wiki in-app, then Wikipedia as a broad fallback. */
    fun search(gameName: String, topic: String, callback: (List<GameGuidePage>?, String?) -> Unit) {
        val safeGame = gameName.trim().take(90).ifBlank { "Game" }
        val safeTopic = topic.trim().take(120).ifBlank { "beginner guide" }
        val blockedTopics = listOf("firearm", "weapon", "gun", "knife", "explosive", "bomb", "drug", "poison", "self harm", "suicide")
        if (blockedTopics.any { safeTopic.lowercase(Locale.ROOT).contains(it) }) {
            main.post { callback(null, "Pencarian topik tersebut tidak tersedia.") }
            return
        }
        thread(name = "Kosmik-Universal-Game-Guide") {
            try {
                val query = "$safeGame $safeTopic"
                val wikiHosts = fandomCandidates(safeGame)
                var results: List<GameGuidePage> = emptyList()
                for (host in wikiHosts) {
                    results = try { searchMediaWiki(host, query) } catch (_: Throwable) { emptyList() }
                    if (results.isNotEmpty()) break
                }
                if (results.isEmpty()) {
                    results = try { searchMediaWiki("id.wikipedia.org", query) } catch (_: Throwable) { emptyList() }
                }
                if (results.isEmpty()) {
                    results = try { searchMediaWiki("en.wikipedia.org", query) } catch (_: Throwable) { emptyList() }
                }
                if (results.isEmpty()) throw IllegalStateException("Belum ada artikel cocok. Coba kata kunci yang lebih spesifik, misalnya nama karakter, map, misi, atau item.")
                main.post { callback(results, null) }
            } catch (t: Throwable) {
                main.post { callback(null, t.message ?: "Pencarian panduan gagal") }
            }
        }
    }

    private fun fandomCandidates(gameName: String): List<String> {
        val key = gameName.lowercase(Locale.ROOT)
        val known = when {
            "minecraft" in key -> listOf("minecraft.fandom.com")
            "genshin" in key -> listOf("genshin-impact.fandom.com")
            "honkai star rail" in key || "hsr" in key -> listOf("honkai-star-rail.fandom.com")
            "wuthering" in key -> listOf("wuthering-waves.fandom.com")
            "roblox" in key || "blox fruits" in key -> listOf("roblox.fandom.com", "blox-fruits.fandom.com")
            "terraria" in key -> listOf("terraria.fandom.com")
            "mobile legends" in key || "mlbb" in key -> listOf("mobile-legends.fandom.com")
            "free fire" in key -> listOf("freefire.fandom.com")
            "fortnite" in key -> listOf("fortnite.fandom.com")
            "valorant" in key -> listOf("valorant.fandom.com")
            "clash of clans" in key -> listOf("clashofclans.fandom.com")
            "clash royale" in key -> listOf("clashroyale.fandom.com")
            "stardew" in key -> listOf("stardewvalley.fandom.com")
            "pokemon" in key -> listOf("pokemon.fandom.com")
            "grand theft auto" in key || "gta" in key -> listOf("gta.fandom.com")
            "zelda" in key || "legend of zelda" in key -> listOf("zelda.fandom.com")
            "elden ring" in key -> listOf("eldenring.fandom.com")
            "dark souls" in key -> listOf("darksouls.fandom.com")
            "warframe" in key -> listOf("warframe.fandom.com")
            "league of legends" in key || "lol" in key -> listOf("leagueoflegends.fandom.com")
            "dota 2" in key -> listOf("dota2.fandom.com")
            "call of duty" in key || "cod mobile" in key -> listOf("callofduty.fandom.com")
            "pubg" in key -> listOf("pubg.fandom.com")
            "apex legends" in key -> listOf("apexlegends.fandom.com")
            "dead by daylight" in key -> listOf("deadbydaylight.fandom.com")
            else -> emptyList()
        }
        // Generic game wiki discovery: many community wikis use a normalized game-title slug.
        // The candidate is harmless to try; failed / nonexistent wikis simply fall through.
        val slug = key.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(55)
        val compact = key.replace(Regex("[^a-z0-9]"), "").take(55)
        val guessed = buildList {
            if (slug.length >= 3) add("$slug.fandom.com")
            if (compact.length >= 4 && compact != slug.replace("-", "")) add("$compact.fandom.com")
        }
        return (if (known.isNotEmpty()) known else guessed.take(1)).distinct().take(2)
    }

    private fun searchMediaWiki(host: String, query: String): List<GameGuidePage> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val api = "https://$host/api.php?action=query&generator=search&gsrsearch=$encoded&gsrlimit=3&prop=extracts%7Cinfo%7Cpageimages&inprop=url&piprop=thumbnail&pithumbsize=420&exintro=1&explaintext=1&exchars=420&format=json&utf8=1"
        val connection = (URL(api).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 7000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val pages = json.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val ordered = mutableListOf<Pair<Int, GameGuidePage>>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val item = pages.optJSONObject(keys.next()) ?: continue
                val title = item.optString("title").trim()
                if (title.isBlank()) continue
                val text = item.optString("extract").replace(Regex("\\s+"), " ").trim()
                val excerpt = text.ifBlank { "Artikel ditemukan. Ringkasan belum tersedia dari sumber ini." }.take(380)
                val candidateUrl = item.optString("fullurl").ifBlank {
                    "https://$host/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}"
                }
                val pageUri = try { java.net.URI(candidateUrl) } catch (_: Throwable) { null }
                val pageUrl = if (pageUri?.scheme == "https" && pageUri.host?.let { it == host || it.endsWith(".$host") } == true) candidateUrl else ""
                val image = item.optJSONObject("thumbnail")?.optString("source").orEmpty()
                val imageUri = try { java.net.URI(image) } catch (_: Throwable) { null }
                val imageHost = imageUri?.host.orEmpty().lowercase(Locale.ROOT)
                val imageUrl = if (imageUri?.scheme == "https" &&
                    (imageHost == "upload.wikimedia.org" || imageHost == "static.wikia.nocookie.net" || imageHost.endsWith(".fandom.com"))) image else ""
                ordered += item.optInt("index", 999) to GameGuidePage(title, excerpt, host, pageUrl, imageUrl)
            }
            return ordered.sortedBy { it.first }.map { it.second }
        } finally { connection.disconnect() }
    }
}
