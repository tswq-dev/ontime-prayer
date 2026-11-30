import Foundation
import AppIntents
import WidgetKit
import UserNotifications

/// «صلّيت» marks, «كتم الأذان القادم» and the reminders set (0.33), kept in the App Group so the widgets «بأزرار» and
/// «صلواتي اليوم» show them and their buttons can change them. A mark is a bit per prayer for each day (Fajr = 1), as on Android.
enum PrayMarks {
    static let file = "marks.json"
    static let PRAY = ["fajr", "dhuhr", "asr", "maghrib", "isha"]
    /// Duha has its own bit after the five (1.0.1, «بأزرار» with Duha); the days in a row count the five only.
    static let MARKS = PRAY + ["duha"]

    private static func load() -> [String: Any] {
        SharedStore.read(file: file).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [String: Any] } ?? [:]
    }
    private static func save(_ o: [String: Any]) {
        guard let d = try? JSONSerialization.data(withJSONObject: o), let s = String(data: d, encoding: .utf8) else { return }
        SharedStore.write(s, file: file)
    }

    /// "fajr:2026-11-26" → the day and its bit.
    static func bit(_ pk: String) -> (date: String, b: Int)? {
        let p = pk.split(separator: ":", maxSplits: 1).map(String.init)
        guard p.count == 2, let i = MARKS.firstIndex(of: p[0]) else { return nil }
        return (p[1], 1 << i)
    }
    static func pk(_ k: String, _ at: Int) -> String { k + ":" + KData.dateKey(at) }

    static func days() -> [String: Int] { (load()["days"] as? [String: Any] ?? [:]).compactMapValues { ($0 as? NSNumber)?.intValue } }
    static func mask(_ date: String) -> Int { days()[date] ?? 0 }
    static func has(_ pk: String) -> Bool { bit(pk).map { mask($0.date) & $0.b != 0 } ?? false }

    static func set(_ pk: String, _ on: Bool) { set([pk], on) }
    static func set(_ pks: [String], _ on: Bool) {
        var o = load(), d = o["days"] as? [String: Any] ?? [:]
        for pk in pks {
            guard let bb = bit(pk) else { continue }
            let m = (d[bb.date] as? NSNumber)?.intValue ?? 0, n = on ? m | bb.b : m & ~bb.b
            d[bb.date] = n == 0 ? nil : n
        }
        // a year and a bit is enough for the days in a row
        let oldest = KData.dateKey(Int(Date().timeIntervalSince1970 * 1000) - 400 * KData.DAY)
        o["days"] = d.filter { $0.key >= oldest }
        save(o)
    }

    /// Days in a row with all five marked, ending on the day of [dayMs] (counted once all five are in) or the day before.
    static func streak(_ dayMs: Int) -> Int {
        let ds = days(), c = KData.cal()
        var t = KData.date(dayMs), n = 0
        if (ds[KData.dateKey(dayMs)] ?? 0) & 31 != 31 { t = c.date(byAdding: .day, value: -1, to: t) ?? t }
        while n < 400, (ds[KData.dateKey(Int(t.timeIntervalSince1970 * 1000))] ?? 0) & 31 == 31 {
            n += 1; t = c.date(byAdding: .day, value: -1, to: t) ?? t
        }
        return n
    }

    /// The adhan to come silently (its time), 0 for none.
    static var mute: Int {
        get { (load()["mute"] as? NSNumber)?.intValue ?? 0 }
        set { var o = load(); o["mute"] = newValue == 0 ? nil : newValue; save(o) }
    }
    static func muted(_ at: Int) -> Bool { let m = mute; return m > 0 && abs(m - at) <= 60_000 }

    /// The reminders set (prayer → when), copied here by the app.
    static var rem: [String: Int] {
        get { (load()["rem"] as? [String: Any] ?? [:]).compactMapValues { ($0 as? NSNumber)?.intValue } }
        set { var o = load(); o["rem"] = newValue; save(o) }
    }

    /// When a widget button was last pressed: the next timeline is short, so the press shows at once (1.0.1).
    static var pressAt: Int {
        get { (load()["press"] as? NSNumber)?.intValue ?? 0 }
        set { var o = load(); o["press"] = newValue; save(o) }
    }
    /// The adhan notifications quieted by the widget, as they were (id → archived content), to put back on «unmute».
    static var quietOrig: [String: String] {
        get { (load()["qorig"] as? [String: String]) ?? [:] }
        set { var o = load(); o["qorig"] = newValue.isEmpty ? nil : newValue; save(o) }
    }

    /// Whether the widget sees the app's notifications (0.34): then muting and reminding are done by the widget itself, at once.
    static var extNotes: Bool {
        get { (load()["ext"] as? Bool) ?? false }
        set { if extNotes != newValue { var o = load(); o["ext"] = newValue; save(o) } }
    }

    /// What «بأزرار» shows (1.0.1): the prayer whose time we are in until it ends, or the one after it once marked.
    static func act(_ d: KData, _ now: Int, _ duha: Bool) -> KData.Act? { d.act(now, duha: duha, has: { has($0) }) }
    /// «ذكّرني قبل خروج الوقت»: the prayer the widget shows (Duha too when it shows it), while it has an end ahead; as the
    /// reminder the notifications set (the page's fields).
    static func remindTarget(_ d: KData, _ now: Int, _ duha: Bool = false) -> [String: Any]? {
        guard let a = act(d, now, duha) else { return nil }
        let k = a.k, start = a.at
        guard let ex = d.day(start)?.optJSONObject("ex")?.optJSONArray(k) as? [[String: Any]],
              ex.contains(where: { (($0["at"] as? NSNumber)?.intValue ?? 0) > now }) else { return nil }
        return ["pk": pk(k, start), "key": k, "title": d.name(k), "ex": ex, "lang": d.ar ? "ar" : "en", "dg": d.arabDigits ? 1 : 0,
                "f12": d.h12 ? 1 : 0, "mins": d.o.optInt("wrm", 0) > 0 ? d.o.optInt("wrm", 0) : d.o.optInt("mins", 20), "rs": d.o.optString("rs", "speak"), "xspk": "spk_exit_" + k]
    }

    /// What the buttons widget shows now.
    static func btns(_ d: KData?, _ now: Int, duha: Bool = false) -> KArt.Btns {
        guard let d, let a = act(d, now, duha) else { return KArt.Btns() }
        let rt = remindTarget(d, now, duha), rp = rt?["pk"] as? String ?? "", nx = d.next(now)
        return KArt.Btns(prayed: a.prayed, muted: nx.map { mute == $0.at } ?? false, reminded: rt != nil && (rem[rp] ?? 0) > now,
                         canPray: a.mark != nil, canRemind: rt != nil, remAt: rem[rp] ?? 0, act: a, muteK: nx?.k ?? "")
    }
    /// What «صلواتي اليوم» shows now.
    static func marks(_ d: KData?, _ now: Int) -> KArt.Marks {
        guard let pd = d?.prayerDay(now) else { return KArt.Marks() }
        return KArt.Marks(done: mask(pd.optString("d")), streak: streak(pd.optLong("fajr")))
    }
}

/// A button on a widget: "pray", "mute", "remind" (".d" after it when «بأزرار» shows Duha), or "p0"…"p4" for a circle of «صلواتي اليوم». A Live Activity intent, so the
/// iPhone runs it in the app, where the notifications are (it marks the day itself in either place).
struct WidgetPressIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "Widget button"
    static var isDiscoverable: Bool = false
    @Parameter(title: "which") var which: String
    init() { which = "" }
    init(_ which: String) { self.which = which }
    func perform() async throws -> some IntentResult {
        await WidgetPress.run(which)
        return .result()
    }
}

/// «صلّيت» and the circles of «صلواتي اليوم» (0.33.1): a plain intent, run by the widget itself so the mark shows at once (through
/// the app it took seconds); the app cancels that prayer's reminders from the waiting list when it next opens.
struct WidgetMarkIntent: AppIntent {
    static var title: LocalizedStringResource = "Widget mark"
    static var isDiscoverable: Bool = false
    @Parameter(title: "which") var which: String
    init() { which = "" }
    init(_ which: String) { self.which = which }
    func perform() async throws -> some IntentResult {
        await WidgetPress.run(which)
        return .result()
    }
}

enum WidgetPress {
    /// Set by the app when it starts: what only the app can do after a press ("prayed|<pk>", "remind|<json>", "unremind|<pk>",
    /// "rebuild"). Without it (run in the extension) the step waits in the group for the app to open.
    static var handler: ((String) async -> Void)?
    static let queue = "presses.json"

    /// «صلّيت» in the widget: no reminder for that prayer any more, at once (1.0.1; the app did it only when it next ran).
    static func noRem(_ pk: String) {
        guard handler == nil else { return }
        var r = PrayMarks.rem; r[pk] = nil; PrayMarks.rem = r
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["rem:" + pk])
    }

    static func run(_ which: String) async {
        let now = Int(Date().timeIntervalSince1970 * 1000)
        guard let d = KData.load(SharedStore.read()) else { return }
        PrayMarks.pressAt = now
        var fx: String? = nil
        let duha = which.hasSuffix(".d")
        switch duha ? String(which.dropLast(2)) : which {
        case "pray":
            // marks the prayer shown and moves on to the next; pressed again, takes the mark off and comes back (1.0.1)
            if let a = PrayMarks.act(d, now, duha), let pk = a.mark {
                if a.prayed { PrayMarks.set(pk, false) } else { PrayMarks.set(pk, true); fx = "prayed|" + pk; noRem(pk) }
            }
        case "p0", "p1", "p2", "p3", "p4":
            // mark that prayer once its time has come, or take the mark off
            if let pd = d.prayerDay(now), let i = Int(which.dropFirst()) {
                let k = PrayMarks.PRAY[i], t = pd.optLong(k)
                if t >= 1 && t <= now {
                    let pk = PrayMarks.pk(k, t)
                    if PrayMarks.has(pk) { PrayMarks.set(pk, false) } else { PrayMarks.set(pk, true); fx = "prayed|" + pk; noRem(pk) }
                }
            }
        case "mute":
            if let nx = d.next(now) {
                let on = PrayMarks.mute != nx.at
                PrayMarks.mute = on ? nx.at : 0; fx = "rebuild"
                // in the widget: that adhan's notification comes quietly now (or as it was again); the app redoes it all when it next runs
                if handler == nil { if on { await quiet(nx.at) } else { await loud() } }
            }
        case "remind":
            if let rt = PrayMarks.remindTarget(d, now, duha), let pk = rt["pk"] as? String {
                let c = UNUserNotificationCenter.current()
                if (PrayMarks.rem[pk] ?? 0) > now {
                    var r = PrayMarks.rem; r[pk] = nil; PrayMarks.rem = r; fx = "unremind|" + pk
                    if handler == nil { c.removePendingNotificationRequests(withIdentifiers: ["rem:" + pk]) }
                } else if let j = try? JSONSerialization.data(withJSONObject: rt), let s = String(data: j, encoding: .utf8) {
                    let mins = rt["mins"] as? Int ?? 20
                    let ex = (rt["ex"] as? [[String: Any]] ?? []).first { (($0["at"] as? NSNumber)?.intValue ?? 0) > now }
                    let xa = (ex?["at"] as? NSNumber)?.intValue ?? now, at = max(now + 3_000, xa - mins * 60_000)
                    var r = PrayMarks.rem; r[pk] = at; PrayMarks.rem = r; fx = "remind|" + s
                    // in the widget: a plain reminder at once; the app puts its own in its place when it next runs
                    if handler == nil {
                        let ar = d.ar, n = UNMutableNotificationContent(), left = max(1, (xa - at + 30_000) / 60_000)
                        n.title = ar ? "باقي \(d.digits(String(left))) دقيقة: \(ex?["name"] as? String ?? "")" : "\(left) min left: \(ex?["name"] as? String ?? "")"
                        n.body = (ex?["name"] as? String ?? "") + " " + (ex?["clock"] as? String ?? "")
                        n.sound = .default; n.categoryIdentifier = "REM"; n.interruptionLevel = .timeSensitive
                        n.userInfo = ["ev": s]   // its «صلّيت» and «ذكّرني بعد» work before the app opens (1.0.1)
                        let tr = UNTimeIntervalNotificationTrigger(timeInterval: max(1, Double(at - now) / 1000), repeats: false)
                        try? await c.add(UNNotificationRequest(identifier: "rem:" + pk, content: n, trigger: tr))
                    }
                }
            }
        default: break
        }
        if let fx {
            if let h = handler { await h(fx) } else { wait(fx) }
        }
        reload()
    }

    /// The adhan at [at]: its notification without a sound (copied in place, same id).
    static func quiet(_ at: Int) async {
        let c = UNUserNotificationCenter.current()
        for r in await c.pendingNotificationRequests() where r.content.categoryIdentifier == "ADHAN" || ((r.content.userInfo["ev"] as? String) ?? "").contains("\"kind\":\"adhan\"") {
            let t = (r.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate() ?? (r.trigger as? UNTimeIntervalNotificationTrigger)?.nextTriggerDate()
            guard let t, abs(Int(t.timeIntervalSince1970 * 1000) - at) <= 60_000, let m = r.content.mutableCopy() as? UNMutableNotificationContent else { continue }
            if let a = try? NSKeyedArchiver.archivedData(withRootObject: r.content, requiringSecureCoding: true) {
                var q = PrayMarks.quietOrig; q[r.identifier] = a.base64EncodedString(); PrayMarks.quietOrig = q
            }
            m.sound = nil
            try? await c.add(UNNotificationRequest(identifier: r.identifier, content: m, trigger: r.trigger))
        }
    }
    /// «Unmute» in the widget: the quieted adhan notifications as they were (same id and time).
    static func loud() async {
        let c = UNUserNotificationCenter.current(), q = PrayMarks.quietOrig
        guard !q.isEmpty else { return }
        for r in await c.pendingNotificationRequests() {
            guard let b = q[r.identifier], let a = Data(base64Encoded: b),
                  let orig = try? NSKeyedUnarchiver.unarchivedObject(ofClass: UNNotificationContent.self, from: a) else { continue }
            try? await c.add(UNNotificationRequest(identifier: r.identifier, content: orig, trigger: r.trigger))
        }
        PrayMarks.quietOrig = [:]
    }

    static func reload() {
        WidgetCenter.shared.reloadTimelines(ofKind: "art.actions")
        WidgetCenter.shared.reloadTimelines(ofKind: "art.prayed")
    }

    private static func wait(_ fx: String) {
        var l = (SharedStore.read(file: queue).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [String] }) ?? []
        l.append(fx)
        if let d = try? JSONSerialization.data(withJSONObject: Array(l.suffix(20))), let s = String(data: d, encoding: .utf8) { SharedStore.write(s, file: queue) }
    }
    /// The steps that waited (the app calls this when it opens).
    static func waiting() -> [String] {
        guard let l = SharedStore.read(file: queue).flatMap({ (try? JSONSerialization.jsonObject(with: $0)) as? [String] }), !l.isEmpty else { return [] }
        SharedStore.write("[]", file: queue)
        return l
    }
}
