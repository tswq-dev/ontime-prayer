package com.tswq.ontimeprayer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Draws every widget with the app's own drawing code (real fonts, real canvas) for a day of sample data,
 * at several moments, so the designs can be checked by eye. CI publishes build/shots, and the wp_*.png
 * pictures become the previews in the phone's widget picker.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WidgetShots {
    private val out = File("build/shots").apply { mkdirs() }
    private class Item(val label: String, val bmp: Bitmap)

    private fun draw(type: String, st: WStyle, d: WData?, now: Long, wDp: Int, hDp: Int, fonts: WFonts, s: Float = 1.5f, b: WidgetArt.Btns = WidgetArt.Btns()): Bitmap =
        if (type == "actions") WidgetArt.renderActions(st, d, now, (wDp * s).toInt(), (hDp * s).toInt(), s, fonts, b)
        else WidgetArt.render(type, st, d, now, (wDp * s).toInt(), (hDp * s).toInt(), s, fonts)

    private fun save(b: Bitmap, f: File) = FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun sheet(name: String, items: List<Item>) {
        val w = 1160; val m = 36; val lab = 34
        var x = m; var y = m; var rowH = 0; val pos = ArrayList<Pair<Int, Int>>()
        for (it in items) {
            if (x > m && x + it.bmp.width > w - m) { x = m; y += rowH + lab + m / 2; rowH = 0 }
            pos += x to y; x += it.bmp.width + m; rowH = max(rowH, it.bmp.height)
        }
        val h = y + rowH + lab + m
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(bmp)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w * .6f, h.toFloat(), 0xFF46677A.toInt(), 0xFF1F2F39.toInt(), Shader.TileMode.CLAMP) })
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f }
        items.forEachIndexed { i, it -> val (px, py) = pos[i]; cv.drawBitmap(it.bmp, px.toFloat(), py.toFloat(), null); cv.drawText(it.label, px.toFloat(), (py + it.bmp.height + 26).toFloat(), tp) }
        save(bmp, File(out, "$name.png"))
    }

    @Test fun shots() {
        // as on a phone set to Arabic (String.format would write Arabic-Indic digits here)
        java.util.Locale.setDefault(java.util.Locale("ar", "SA"))
        val ctx = RuntimeEnvironment.getApplication()
        val fonts = WFonts.get(ctx.assets)
        val all = JSONObject(javaClass.classLoader!!.getResource("wdata.json")!!.readText())
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Riyadh"))   // the sample day is in Saudi time
        val ar = WData(all.getJSONObject("ar")); val en = WData(all.getJSONObject("en"))
        val day = all.getJSONObject("ar").getJSONArray("days").getJSONObject(1)
        val ex = day.getJSONObject("ex"); val mn = 60_000L
        val asrEnd = ex.getJSONArray("asr").getJSONObject(0).getLong("at")
        val moments = linkedMapOf(
            "1-fajr" to day.getLong("fajr") + 25 * mn, "2-duha" to day.getLong("duha") + 120 * mn, "3-asr" to asrEnd - 20 * mn,
            "4-maghrib" to day.getLong("maghrib") + 12 * mn, "5-night" to day.getLong("isha") + 180 * mn)
        val types = WidgetArt.TYPES
        org.junit.Assert.assertEquals("2026-11-19", WData.dateKey(asrEnd))
        org.junit.Assert.assertNotNull("the day must be found with an Arabic locale", ar.day(asrEnd))
        fun dflt(t: String) = WStyle.defaultFor(t)
        fun sz(t: String) = WidgetUpdater.defaultDp(t)

        for ((label, now) in moments)
            sheet("sheet-$label", types.map { t -> Item(t, draw(t, dflt(t), ar, now, sz(t).first, sz(t).second, fonts)) })
        val asr = moments["3-asr"]!!
        sheet("sheet-6-en", types.map { t -> Item(t, draw(t, dflt(t), en, asr, sz(t).first, sz(t).second, fonts)) })
        sheet("sheet-7-backgrounds", types.filter { it != "pano" && it != "window" }.flatMap { t ->
            listOf("light", "dark", "clear").map { bg -> Item("$t $bg", draw(t, dflt(t).copy(bg = bg), ar, asr, sz(t).first, sz(t).second, fonts)) } })
        val mg = moments["4-maghrib"]!!
        sheet("sheet-8-fonts", listOf("script", "orbit", "line", "actions", "ring").flatMap { t ->
            listOf("kufi", "ruqaa", "naskh").map { f -> Item("$t $f", draw(t, dflt(t).copy(font = f, bg = "dark"), ar, mg, sz(t).first, sz(t).second, fonts)) } })
        val duha = moments["2-duha"]!!
        val rows = listOf(setOf("times") to 90, setOf("times", "exit") to 120, setOf("count") to 70, setOf("count", "times", "exit") to 170,
            setOf("city", "date", "count") to 120, setOf("city", "date", "count", "times", "exit", "iqama") to 350,
            setOf("times", "exit", "sunrise") to 120, setOf("times", "exit", "sunrise", "duha") to 120)
        sheet("sheet-9-table", rows.flatMap { (r, h) -> listOf("sky", "light").map { bg -> Item(r.joinToString("+") + " $bg", draw("table", WStyle(bg, "kufi", r), ar, duha, 340, h, fonts)) } })
        val dh = day.getLong("dhuhr")
        sheet("sheet-10-states", listOf(
            Item("exit: no time now", draw("exit", dflt("exit").copy(bg = "dark", rows = emptySet()), ar, dh - 10 * mn, 340, 90, fonts)),
            Item("exit: fajr", draw("exit", dflt("exit").copy(rows = emptySet()), ar, day.getLong("fajr") + 30 * mn, 340, 90, fonts)),
            Item("actions: done", draw("actions", WStyle("dark", "kufi", emptySet()), ar, asr, 340, 170, fonts, b = WidgetArt.Btns(prayed = true, muted = true, reminded = true))),
            Item("actions: nothing to pray", draw("actions", WStyle("light", "kufi", emptySet()), ar, dh - 10 * mn, 340, 170, fonts, b = WidgetArt.Btns(canPray = false))),
            Item("no data", draw("ring", dflt("ring"), null, asr, 170, 170, fonts)),
            Item("ring 2x2 big", draw("ring", dflt("ring"), ar, moments["5-night"]!!, 250, 250, fonts)),
            Item("pano wide", draw("pano", dflt("pano"), ar, mg, 520, 200, fonts))))

        // what each widget shows: everything on, then only the name
        sheet("sheet-11-show-all", types.map { t -> val all = WStyle.SHOW[t]!!.first.toSet()
            Item("$t: all", draw(t, dflt(t).copy(rows = all), ar, asr, sz(t).first, sz(t).second, fonts)) })
        sheet("sheet-12-show-none", types.filter { it != "table" }.map { t -> Item("$t: none", draw(t, dflt(t).copy(rows = emptySet()), ar, asr, sz(t).first, sz(t).second, fonts)) })
        // the phone's colours (a sample palette) and the framed sky widgets
        WidgetArt.dyn = intArrayOf(0xFFF3DDE6.toInt(), 0xFFE9D3F0.toInt(), 0xFF3B1F33.toInt(), 0xFF6E5468.toInt(), 0xFF9C3F78.toInt())
        sheet("sheet-13-phone-colours", listOf("pano", "window", "orbit", "ring", "table", "exit", "line", "moon").map { t ->
            Item("$t dyn", draw(t, dflt(t).copy(bg = "dyn"), ar, asr, sz(t).first, sz(t).second, fonts)) } +
            listOf("light", "dark").flatMap { bg -> listOf("pano", "window").map { t -> Item("$t $bg", draw(t, dflt(t).copy(bg = bg), ar, mg, sz(t).first, sz(t).second, fonts)) } })

        // after the Dhuhr adhan, before its iqama: the widgets stay on Dhuhr with "Iqama in …"
        val iqNow = day.getLong("dhuhr") + 6 * mn
        sheet("sheet-14-iqama", types.map { t -> Item(t, draw(t, dflt(t).let { if (t == "table") it.copy(rows = setOf("count", "times", "iqama")) else it }, ar, iqNow, sz(t).first, if (t == "table") 200 else sz(t).second, fonts)) })

        // sizes like the owner's phone, the stretched name, and the three weights
        val fajrEve = day.getLong("isha") + 6 * 60 * mn
        sheet("sheet-15-balance", listOf(
            Item("script 360x100 clear", draw("script", dflt("script"), ar, fajrEve, 360, 100, fonts)),
            Item("script dark, not stretched", draw("script", dflt("script").copy(bg = "dark", kl = 0), ar, fajrEve, 360, 100, fonts)),
            Item("actions 360x196", draw("actions", WStyle("dark", "kufi", setOf("count", "time")), ar, fajrEve, 360, 196, fonts)),
            Item("exit just before 360x110", draw("exit", dflt("exit").copy(bg = "dark"), ar, fajrEve, 360, 110, fonts)),
            Item("line 360x130", draw("line", dflt("line").copy(bg = "dark", rows = setOf("time", "hijri")), ar, fajrEve, 360, 130, fonts)),
            Item("script stretch 3", draw("script", dflt("script").copy(bg = "dark", kl = 3), ar, fajrEve, 360, 100, fonts)),
            Item("script stretch 7 (default)", draw("script", dflt("script").copy(bg = "dark"), ar, asr, 360, 100, fonts)),
            Item("actions stretch 7", draw("actions", WStyle("dark", "kufi", setOf("count", "time")), ar, asr, 360, 196, fonts)),
            Item("line: the name alone", draw("line", dflt("line").copy(bg = "dark", rows = emptySet()), ar, fajrEve, 360, 100, fonts)),
            Item("line: name + time", draw("line", dflt("line").copy(bg = "dark", rows = setOf("time")), ar, fajrEve, 360, 100, fonts)),
            Item("exit tall, before fajr", draw("exit", dflt("exit").copy(bg = "dark"), ar, fajrEve, 360, 130, fonts)),
            Item("exit tall, asr with bar", draw("exit", dflt("exit").copy(bg = "dark"), ar, asr, 360, 130, fonts)),
            Item("table tall", draw("table", WStyle("dark", "kufi", setOf("times", "exit")), ar, asr, 360, 130, fonts))) +
            listOf("kufi", "ruqaa", "naskh").flatMap { f -> listOf("l", "m", "b").map { w ->
                Item("$f name $w / times $w", draw("script", WStyle("dark", f, setOf("time", "count"), nw = w, dw = w), ar, asr, 340, 90, fonts)) } })

        // the four extra widgets (0.14): each in its two sizes, through the day; Ramadan from a copy of the days set in Ramadan
        WidgetArt.dyn = null
        val rj = JSONObject(all.getJSONObject("ar").toString()); val rd = rj.getJSONArray("days")
        for (i in 0 until rd.length()) rd.getJSONObject(i).put("hmn", if (i <= 16) 9 else 10).put("hd", (if (i <= 16) 13 + i else i - 16).toString()).put("hm", if (i <= 16) "رمضان" else "شوال")
        val ram = WData(rj)
        fun ex(t: String, st: WStyle, d: WData, now: Long, w: Int, h: Int) = draw(t, st, d, now, w, h, fonts)
        WidgetArt.marks = WidgetArt.Marks(0b00011, 6)
        val pr = listOf(Item("prayed 4x1 asr, 2 done", ex("prayed", dflt("prayed"), ar, asr, 340, 90)),
            Item("prayed 2x2", ex("prayed", dflt("prayed"), ar, asr, 170, 170)),
            Item("prayed light 2x2", ex("prayed", dflt("prayed").copy(bg = "light"), ar, asr, 170, 170)))
        WidgetArt.marks = WidgetArt.Marks(0b11111, 7)
        val pr2 = listOf(Item("prayed all done, night", ex("prayed", dflt("prayed").copy(bg = "sky"), ar, moments["5-night"]!!, 340, 90)),
            Item("prayed en", ex("prayed", dflt("prayed"), en, asr, 340, 90)))
        WidgetArt.marks = WidgetArt.Marks(0, 0)
        val pr3 = listOf(Item("prayed none, no names", ex("prayed", dflt("prayed").copy(rows = setOf("now")), ar, day.getLong("fajr") + 20 * mn, 340, 90)))
        sheet("sheet-16-extra", pr + pr2 + pr3 + listOf(
            Item("night 2x2 evening", ex("night", dflt("night"), ar, mg, 170, 170)),
            Item("night 2x2 in the third", ex("night", dflt("night"), ar, day.getLong("fajr") + WData.DAY - 50 * mn, 170, 170)),
            Item("night 4x1 at night", ex("night", dflt("night"), ar, moments["5-night"]!!, 340, 90)),
            Item("night 4x1 light, day", ex("night", dflt("night").copy(bg = "light"), ar, asr, 340, 90)),
            Item("night en", ex("night", dflt("night"), en, moments["5-night"]!!, 340, 90)),
            Item("ramadan 4x2 fasting", ex("ramadan", dflt("ramadan"), ram, asr, 340, 170)),
            Item("ramadan 4x2 suhoor", ex("ramadan", dflt("ramadan"), ram, moments["5-night"]!!, 340, 170)),
            Item("ramadan 2x2 fasting", ex("ramadan", dflt("ramadan"), ram, asr, 170, 170)),
            Item("ramadan 2x2 suhoor sky", ex("ramadan", dflt("ramadan").copy(bg = "sky"), ram, moments["5-night"]!!, 170, 170)),
            Item("ramadan 4x2 outside", ex("ramadan", dflt("ramadan"), ar, asr, 340, 170)),
            Item("ramadan 2x2 outside light", ex("ramadan", dflt("ramadan").copy(bg = "light"), ar, asr, 170, 170)),
            Item("white 4x2", ex("white", dflt("white"), ar, asr, 340, 170)),
            Item("white 4x2 dark", ex("white", dflt("white").copy(bg = "dark"), ar, asr, 340, 170)),
            Item("white 2x2", ex("white", dflt("white"), ar, asr, 170, 170)),
            Item("white 4x2 on the 14th", ex("white", dflt("white"), ar, asr + 5 * WData.DAY, 340, 170)),
            Item("white en", ex("white", dflt("white"), en, asr, 340, 170))))
        // Friday's name and no iqama wait; the time since the adhan; kashida split between two joints (0.19)
        val friD = ar.day(day.getLong("dhuhr") + WData.DAY)!!; val fdh = friD.getLong("dhuhr")
        val arS = WData(JSONObject(all.getJSONObject("ar").toString()).put("ia", "since")); val asr5 = day.getLong("asr") + 5 * mn
        // the table's city and date on one line (0.20): at the end on top (default), in the middle on top, at the bottom;
        // with and without the exit times, in three heights; the spare height goes to the headline and equally above and below
        val tz5 = day.getLong("dhuhr") - 317 * mn
        val thead = setOf("city", "date", "count", "times")
        sheet("sheet-25-table-head", listOf("l", "c", "b").flatMap { hp -> listOf(
            Item("$hp", draw("table", dflt("table").copy(rows = thead, hp = hp), ar, tz5, 340, 170, fonts)),
            Item("$hp exit", draw("table", dflt("table").copy(rows = thead + "exit", hp = hp), ar, tz5, 340, 170, fonts)),
            Item("$hp 4x1", draw("table", dflt("table").copy(rows = thead, hp = hp), ar, tz5, 340, 110, fonts)),
            Item("$hp 4x3", draw("table", dflt("table").copy(rows = thead + "iqama", hp = hp), ar, tz5, 340, 250, fonts))) } +
            listOf(Item("l en", draw("table", dflt("table").copy(rows = thead, hp = "l"), en, tz5, 340, 170, fonts)),
                Item("l times only", draw("table", dflt("table").copy(rows = setOf("times", "exit")), ar, tz5, 340, 170, fonts)),
                Item("l city only", draw("table", dflt("table").copy(rows = setOf("city", "count", "times")), ar, tz5, 340, 170, fonts))))
        // the one-line widget with the day or the date (0.22.6): each choice, plain and stretched, on dark and see-through, and in English
        val gj = JSONObject(all.getJSONObject("ar").toString()); val gd = gj.getJSONArray("days")
        for (i in 0 until gd.length()) gd.getJSONObject(i).put("gr", "23 نوفمبر 2026")
        val arG = WData(gj); val ej = JSONObject(all.getJSONObject("en").toString()); val ed = ej.getJSONArray("days")
        for (i in 0 until ed.length()) ed.getJSONObject(i).put("gr", "23 November 2026")
        val enG = WData(ej)
        sheet("sheet-26-line-date", listOf("day", "hijri", "greg", "dayh").flatMap { ln -> listOf(
            Item("$ln", draw("line", dflt("line").copy(bg = "dark", ln = ln), arG, tz5, 340, 90, fonts)),
            Item("$ln stretch 7", draw("line", dflt("line").copy(bg = "dark", ln = ln, kl = 7), arG, tz5, 340, 90, fonts)),
            Item("$ln clear", draw("line", dflt("line").copy(ln = ln), arG, tz5, 340, 90, fonts))) } +
            listOf(Item("hijri en", draw("line", dflt("line").copy(bg = "dark", ln = "hijri"), enG, tz5, 340, 90, fonts)),
                Item("dayh 4x1 narrow", draw("line", dflt("line").copy(bg = "dark", ln = "dayh"), arG, tz5, 250, 90, fonts)),
                Item("prayer (as before)", draw("line", dflt("line").copy(bg = "dark"), arG, tz5, 340, 90, fonts))))
        // «ليلي» (0.23): navy with the writing in gold, across the kinds that take a background
        val nv = { t: String -> dflt(t).copy(bg = "navy") }
        sheet("sheet-27-navy", listOf(
            Item("line", draw("line", nv("line"), arG, tz5, 340, 90, fonts)),
            Item("line day", draw("line", nv("line").copy(ln = "day"), arG, tz5, 340, 90, fonts)),
            Item("line hijri", draw("line", nv("line").copy(ln = "hijri"), arG, tz5, 340, 90, fonts)),
            Item("script", draw("script", nv("script"), arG, tz5, 340, 90, fonts)),
            Item("table", draw("table", nv("table"), arG, tz5, 340, 170, fonts)),
            Item("actions", draw("actions", nv("actions"), arG, tz5, 340, 170, fonts)),
            Item("window", draw("window", nv("window"), arG, tz5, 170, 170, fonts)),
            Item("ring", draw("ring", nv("ring"), arG, tz5, 170, 170, fonts)),
            Item("clock", draw("clock", nv("clock"), arG, tz5, 170, 170, fonts)),
            Item("moon", draw("moon", nv("moon"), arG, tz5, 170, 170, fonts)),
            Item("exit", draw("exit", nv("exit"), arG, tz5, 340, 90, fonts)),
            Item("ribbon", draw("ribbon", nv("ribbon"), arG, tz5, 340, 96, fonts)),
            Item("column", draw("column", nv("column"), arG, tz5, 170, 340, fonts)),
            Item("night", draw("night", nv("night"), arG, tz5, 170, 170, fonts)),
            Item("white", draw("white", nv("white"), arG, tz5, 340, 170, fonts)),
            Item("en table", draw("table", nv("table"), enG, tz5, 340, 170, fonts))))
        // «بأزرار» (1.0.1): the prayer whose time is in until it ends, «صلّيت» moving on to the next, Duha when shown
        fun ab(d: WData, now: Long, duha: Boolean, marked: Set<String> = emptySet()): WidgetArt.Btns {
            val a = d.act(now, duha) { it in marked } ?: return WidgetArt.Btns()
            return WidgetArt.Btns(prayed = a.prayed, canPray = a.mark != null, act = a, muteK = d.next(now)?.k ?: "")
        }
        val asrAt = day.getLong("asr"); val asrPk = setOf("asr:" + WData.dateKey(asrAt)); val st2 = dflt("actions").copy(rows = setOf("count", "time"))
        val sr = day.getLong("sunrise"); val du = day.getLong("duha")
        sheet("sheet-28-actions-now", listOf(
            Item("asr +5m iqama", draw("actions", st2, ar, asrAt + 5 * mn, 340, 170, fonts, b = ab(ar, asrAt + 5 * mn, false))),
            Item("asr +5m since", draw("actions", st2, arS, asrAt + 5 * mn, 340, 170, fonts, b = ab(arS, asrAt + 5 * mn, false))),
            Item("asr +40m ends", draw("actions", st2, ar, asrAt + 40 * mn, 340, 170, fonts, b = ab(ar, asrAt + 40 * mn, false))),
            Item("asr prayed -> maghrib", draw("actions", st2, ar, asrAt + 40 * mn, 340, 170, fonts, b = ab(ar, asrAt + 40 * mn, false, asrPk))),
            Item("after sunrise, no duha", draw("actions", st2, ar, sr + 5 * mn, 340, 170, fonts, b = ab(ar, sr + 5 * mn, false))),
            Item("after sunrise, duha", draw("actions", st2.copy(rows = setOf("count", "time", "duha")), ar, sr + 5 * mn, 340, 170, fonts, b = ab(ar, sr + 5 * mn, true))),
            Item("duha in", draw("actions", st2.copy(rows = setOf("count", "time", "duha")), ar, du + 20 * mn, 340, 170, fonts, b = ab(ar, du + 20 * mn, true))),
            Item("light asr", draw("actions", st2.copy(bg = "light"), ar, asrAt + 40 * mn, 340, 170, fonts, b = ab(ar, asrAt + 40 * mn, false))),
            Item("en asr +40m", draw("actions", st2, en, asrAt + 40 * mn, 340, 170, fonts, b = ab(en, asrAt + 40 * mn, false))),
            Item("4x2 small", draw("actions", st2, ar, asrAt + 40 * mn, 300, 150, fonts, b = ab(ar, asrAt + 40 * mn, false)))))
        sheet("sheet-24-friday-since", listOf(
            Item("table fri -30m", draw("table", dflt("table"), ar, fdh - 30 * mn, 340, 170, fonts)),
            Item("column fri +5m", draw("column", dflt("column"), ar, fdh + 5 * mn, 170, 340, fonts)),
            Item("line fri -30m", draw("line", dflt("line"), ar, fdh - 30 * mn, 340, 90, fonts)),
            Item("table asr+5 iq", draw("table", dflt("table").copy(rows = setOf("count", "times")), ar, asr5, 340, 170, fonts)),
            Item("table asr+5 since", draw("table", dflt("table").copy(rows = setOf("count", "times")), arS, asr5, 340, 170, fonts)),
            Item("column asr+5 since", draw("column", dflt("column"), arS, asr5, 170, 340, fonts)),
            Item("script C", draw("script", dflt("script"), ar, day.getLong("maghrib") - 40 * mn, 340, 90, fonts)),
            Item("script C isha", draw("script", dflt("script"), ar, day.getLong("isha") - 40 * mn, 340, 90, fonts))))
        // the sky background pinned to a moment of the day (0.18.9), all at the same real time (before Maghrib)
        val now9 = day.getLong("maghrib") - 84 * mn
        sheet("sheet-23-sky-pin", listOf("", "fajr:20", "sunrise:8", "dhuhr:0", "asr:40", "maghrib:6", "isha:90").flatMap { sp -> listOf(
            Item("table " + sp.ifEmpty { "live" }, draw("table", dflt("table").copy(bg = "sky", sp = sp), ar, now9, 340, 170, fonts)),
            Item("pano " + sp.ifEmpty { "live" }, draw("pano", dflt("pano").copy(sp = sp), ar, now9, 340, 170, fonts))) })
        // the countdown formats (0.18.1), 1 h 24 min before Maghrib
        val c84 = day.getLong("maghrib") - 84 * mn
        sheet("sheet-17-countdown", listOf("hm", "clock", "m", "text").flatMap { f -> listOf(
            Item("script $f", draw("script", dflt("script").copy(cf = f), ar, c84, 340, 90, fonts)),
            Item("clock $f", draw("clock", dflt("clock").copy(cf = f), ar, c84, 170, 170, fonts)),
            Item("ring $f", draw("ring", dflt("ring").copy(cf = f), ar, c84, 170, 170, fonts)),
            Item("line en $f", draw("line", dflt("line").copy(cf = f), en, c84, 340, 90, fonts))) })

        // the stretched name in more widgets (0.18.2), at 7 (fills its space, never past it): before Maghrib in the default size,
        // before Isha in a second size; the clear ones on green to show the frame; English stays as it is
        val ish = day.getLong("isha") - 40 * mn
        val more = linkedMapOf("pano" to (520 to 200), "window" to (250 to 250), "orbit" to (300 to 150), "line" to (360 to 130),
            "exit" to (360 to 130), "ring" to (250 to 250), "clock" to (250 to 250))
        fun k7(t: String, f: String = "kufi") = dflt(t).copy(font = f, kl = 7).let { if (it.bg == "clear") it.copy(bg = "dark") else it }
        sheet("sheet-18-kashida", more.flatMap { (t, big) -> listOf("kufi", "ruqaa", "naskh").map { f -> Item("$t $f 7", draw(t, k7(t, f), ar, c84, sz(t).first, sz(t).second, fonts)) } +
            listOf("kufi", "ruqaa", "naskh").map { f -> Item("$t ${big.first}x${big.second} $f 7", draw(t, k7(t, f), ar, ish, big.first, big.second, fonts)) } } +
            more.keys.map { t -> Item("$t en 7", draw(t, k7(t), en, ish, sz(t).first, sz(t).second, fonts)) })

        // the table's big headline: countdown at the end, the name from the start up to it, as tall as the free band;
        // stretched at 7 (the table's default) or plain at 0. Before Maghrib, before Isha and before Dhuhr; English mirrored.
        // "+count": the default rows (times, exit) and the countdown; "5 rows": city, date, count, times, exit
        val dz = day.getLong("dhuhr") - 50 * mn
        val cte = setOf("count", "times", "exit"); val full = setOf("city", "date", "count", "times", "exit"); val cdc = setOf("city", "date", "count")
        fun tb(label: String, bg: String, f: String, r: Set<String>, kl: Int, d: WData, now: Long, w: Int, h: Int) =
            Item("$label ${w}x$h $f $kl $bg", draw("table", WStyle(bg, f, r, kl = kl), d, now, w, h, fonts))
        sheet("sheet-19-table-headline",
            listOf("kufi", "ruqaa", "naskh").flatMap { f -> listOf(7, 0).map { k -> tb("maghrib +count", "sky", f, cte, k, ar, c84, sz("table").first, sz("table").second) } } +
            listOf("kufi", "ruqaa", "naskh").map { f -> tb("isha 5 rows", "light", f, full, 7, ar, ish, 340, 170) } +
            listOf("kufi", "ruqaa", "naskh").map { f -> tb("dhuhr city+date+count", "sky", f, cdc, 7, ar, dz, 340, 120) } +
            listOf(tb("dhuhr city+date+count", "light", "naskh", cdc, 0, ar, dz, 340, 120),
                tb("isha 5 rows", "sky", "kufi", full, 7, ar, ish, 360, 130), tb("isha 5 rows", "sky", "naskh", full, 0, ar, ish, 360, 130),
                tb("maghrib count only", "light", "kufi", setOf("count"), 7, ar, c84, 340, 70), tb("maghrib count only", "light", "naskh", setOf("count"), 7, ar, c84, 340, 70),
                tb("isha 5 rows+iqama", "sky", "kufi", full + "iqama", 7, ar, ish, 340, 350),
                tb("dhuhr iqama wait", "sky", "ruqaa", setOf("count", "times", "iqama"), 7, ar, iqNow, 340, 200),
                tb("en maghrib +count", "sky", "kufi", cte, 7, en, c84, sz("table").first, sz("table").second),
                tb("en isha count only", "light", "kufi", setOf("count"), 7, en, ish, 340, 70)))

        // the column (2×4, "2x4" = its default 170x340): the next prayer stretched over the day's rows. Before Maghrib and while
        // waiting for the Isha iqama, each font on its own background; then the other sizes (shorter ones drop the moon,
        // the date, the exit line in turn; taller ones grow). Labels are short so they fit under the narrow ones
        val iqIsha = day.getLong("isha") + 6 * mn
        val colAll = WStyle.SHOW["column"]!!.first.toSet(); val colDef = WStyle.SHOW["column"]!!.second
        fun cl(label: String, f: String, bg: String, d: WData, now: Long, w: Int, h: Int, r: Set<String> = colDef, kl: Int = 7) =
            Item("$label $f $bg" + (if (kl != 7) " kl $kl" else ""), draw("column", WStyle(bg, f, r, kl = kl), d, now, w, h, fonts))
        val fb = listOf("kufi" to "sky", "ruqaa" to "light", "naskh" to "dark")
        sheet("sheet-20-column",
            fb.map { (f, bg) -> cl("2x4 maghrib", f, bg, ar, c84, 170, 340) } + fb.map { (f, bg) -> cl("2x4 isha iq.", f, bg, ar, iqIsha, 170, 340) } +
            fb.map { (f, bg) -> cl("170x250", f, bg, ar, c84, 170, 250) } +
            listOf(cl("250x400 isha, all rows", "kufi", "dark", ar, ish, 250, 400, colAll), cl("250x400 dhuhr", "naskh", "light", ar, dz, 250, 400),
                cl("250x400 duha, all rows", "ruqaa", "sky", ar, day.getLong("duha") + 30 * mn, 250, 400, colAll),
                cl("170x190", "kufi", "sky", ar, c84, 170, 190), cl("2x4 night", "kufi", "sky", ar, moments["5-night"]!!, 170, 340),
                cl("2x4 name only", "naskh", "sky", ar, dz, 170, 340, emptySet()), cl("2x4", "kufi", "dark", ar, c84, 170, 340, kl = 0),
                cl("2x4 en +time", "kufi", "sky", en, c84, 170, 340, colDef + "time")))

        // the moon made tall: today's prayers fill the middle once each row gets 19 dp; the default size stays as it was
        sheet("sheet-21-moon-tall", listOf(
            Item("moon 170x170 default", draw("moon", dflt("moon"), ar, c84, 170, 170, fonts)),
            Item("moon 170x250 (too short: as before)", draw("moon", dflt("moon"), ar, c84, 170, 250, fonts)),
            Item("moon 170x340 sky", draw("moon", dflt("moon"), ar, c84, 170, 340, fonts)),
            Item("moon 170x340 dark isha iqama", draw("moon", dflt("moon").copy(bg = "dark"), ar, iqIsha, 170, 340, fonts)),
            Item("moon 220x420 light", draw("moon", dflt("moon").copy(bg = "light"), ar, ish, 220, 420, fonts)),
            Item("moon 220x420 sky, no next", draw("moon", dflt("moon").copy(rows = setOf("wd")), ar, c84, 220, 420, fonts)),
            Item("moon 170x340 en", draw("moon", dflt("moon"), en, c84, 170, 340, fonts))))

        // the table's headline centred by the drawn name's own ink between the city/date line (or the frame) and the times row
        sheet("sheet-22-table-centred", listOf("kufi", "naskh").flatMap { f -> listOf(
            tb("maghrib +count", "sky", f, cte, 7, ar, c84, 340, 170), tb("isha 5 rows", "light", f, full, 7, ar, ish, 340, 170),
            tb("maghrib 5 rows", "sky", f, full, 7, ar, c84, 340, 170), tb("isha 5 rows", "sky", f, full, 7, ar, ish, 360, 130),
            tb("dhuhr 5 rows", "dark", f, full, 7, ar, dz, 340, 200), tb("dhuhr +count", "dark", f, cte, 7, ar, dz, 340, 200)) } +
            listOf(tb("isha 5 rows", "light", "naskh", full, 0, ar, ish, 340, 170), tb("en maghrib 5 rows", "sky", "kufi", full, 7, en, c84, 340, 170)))
        WidgetArt.marks = WidgetArt.Marks(0b00011, 6)

        // previews for the widget picker: golden afternoon, the clear ones on green so they show on any picker
        for (t in types) {
            val st = dflt(t).let { if (it.bg == "clear") it.copy(bg = "dark") else it }
            save(draw(t, st, ar, asr, sz(t).first, sz(t).second, fonts, 2f), File(out, "wp_$t.png"))
        }
    }

    /** For a design review (1.0.2): every design with every choice of what it shows (its default, all, none, each one alone,
     *  the default with each one added or taken away), at the iPhone's sizes for it and Android's, light too. combo-<type>.png */
    @Test fun combos() {
        java.util.Locale.setDefault(java.util.Locale("ar", "SA"))
        val ctx = RuntimeEnvironment.getApplication(); val fonts = WFonts.get(ctx.assets)
        val all = JSONObject(javaClass.classLoader!!.getResource("wdata.json")!!.readText())
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Riyadh"))
        // the Gregorian date, as the page sends it (1.0.3: the fixture had none, so «التاريخ الميلادي» drew nothing)
        all.getJSONObject("ar").getJSONArray("days").let { ds -> for (i in 0 until ds.length()) ds.getJSONObject(i).put("gr", "${22 + i} نوفمبر 2026") }
        val ar = WData(all.getJSONObject("ar")); val day = all.getJSONObject("ar").getJSONArray("days").getJSONObject(1); val mn = 60_000L
        // mid-afternoon: Asr's time is in, its end ahead, Maghrib next; and late evening for the night designs
        val asr = day.getLong("asr") + 40 * mn; val eve = day.getLong("isha") + 150 * mn
        val ios = mapOf("pano" to "ml", "window" to "s", "ring" to "s", "orbit" to "m", "script" to "ms", "table" to "ml", "clock" to "s", "moon" to "s",
            "ribbon" to "m", "exit" to "m", "line" to "m", "night" to "sm", "ramadan" to "ms", "white" to "ms", "column" to "l", "actions" to "m", "prayed" to "ms", "infoline" to "m", "tiles" to "ms")
        fun dp(f: Char) = when (f) { 's' -> 158 to 158; 'm' -> 338 to 158; else -> 338 to 354 }
        fun btns(d: WData, now: Long): WidgetArt.Btns { val a = d.act(now, false) { false } ?: return WidgetArt.Btns()
            return WidgetArt.Btns(prayed = a.prayed, canPray = a.mark != null, act = a, muteK = d.next(now)?.k ?: "") }
        for (t in WidgetArt.TYPES) {
            val (opts, def) = WStyle.SHOW[t] ?: continue
            val base = WStyle.defaultFor(t); val now = if (t == "night" || t == "moon") eve else asr
            val andr = WidgetUpdater.defaultDp(t); val (w0, h0) = ios[t]?.first()?.let { dp(it) } ?: andr
            fun one(label: String, rows: Set<String>, w: Int = w0, h: Int = h0, bg: String = base.bg) =
                Item(label, draw(t, base.copy(rows = rows, bg = bg), ar, now, w, h, fonts, 1.5f, if (t == "actions") btns(ar, now) else WidgetArt.Btns()))
            val items = ArrayList<Item>()
            items += one("default", def); items += one("all", opts.toSet()); items += one("none", emptySet())
            for (r in opts) items += one("only $r", setOf(r))
            for (r in opts) items += if (r in def) one("default -$r", def - r) else one("default +$r", def + r)
            items += one("all, light", opts.toSet(), bg = "light"); items += one("default, dark", def, bg = "dark")
            ios[t]?.drop(1)?.forEach { f -> val (w, h) = dp(f); items += one("iPhone $f default", def, w, h); items += one("iPhone $f all", opts.toSet(), w, h) }
            if (andr != (w0 to h0)) { items += one("Android ${andr.first}x${andr.second} default", def, andr.first, andr.second); items += one("Android ${andr.first}x${andr.second} all", opts.toSet(), andr.first, andr.second) }
            sheet("combo-$t", items)
        }
    }
}
