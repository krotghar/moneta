import AppIntents
import WidgetKit

/// The state of the money at `date`.
struct MoneyEntry: TimelineEntry {
    let date: Date
    let snapshot: Snapshot?

    var month: Snapshot.Month? { snapshot?.month(at: date) }
    var pace: Snapshot.Pace? { snapshot?.day(at: date)?.pace }
    /// There is nothing to show until the app is opened.
    var isEmpty: Bool { snapshot?.day(at: date) == nil }

    static func now(in context: TimelineProviderContext) -> MoneyEntry {
        MoneyEntry(date: .now, snapshot: Snapshot.read() ?? (context.isPreview ? .sample : nil))
    }

    static var placeholder: MoneyEntry { MoneyEntry(date: .now, snapshot: .sample) }

    enum Turn { case day, month }

    /// Now and every turn of the day or of the month the snapshot knows of. The app asks for a new timeline when the numbers change.
    static func timeline(turn: Turn) -> Timeline<MoneyEntry> {
        let now = Date.now
        let nothing = MoneyEntry(date: now, snapshot: nil)
        // The file does not open before the first unlock.
        guard let snapshot = Snapshot.read() else { return Timeline(entries: [nothing], policy: .after(now + 30 * 60)) }
        guard let today = snapshot.day(at: now) else { return Timeline(entries: [nothing], policy: .never) }
        var month = today.month
        let turns = snapshot.days.filter { day in
            defer { month = max(month, day.month) }
            return day.from > now.timeIntervalSince1970 && (turn == .day || day.month > month)
        }
        let dates = turns.prefix(7).map(\.from) + (turns.count <= 7 ? [snapshot.until] : [])
        return Timeline(entries: [now] + dates.map(Date.init(timeIntervalSince1970:)), snapshot: snapshot)
    }
}

private extension Timeline where EntryType == MoneyEntry {
    init(entries dates: [Date], snapshot: Snapshot) {
        self.init(entries: dates.map { MoneyEntry(date: $0, snapshot: snapshot) }, policy: .atEnd)
    }
}

/// For the widgets without settings.
struct MoneyProvider: TimelineProvider {
    let turn: MoneyEntry.Turn

    func placeholder(in context: Context) -> MoneyEntry { .placeholder }
    func getSnapshot(in context: Context, completion: @escaping (MoneyEntry) -> Void) { completion(.now(in: context)) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<MoneyEntry>) -> Void) { completion(MoneyEntry.timeline(turn: turn)) }
}

/// A widget with settings: `choice` is what the user has chosen there.
struct ChosenEntry<Choice: WidgetConfigurationIntent>: TimelineEntry {
    let money: MoneyEntry
    let choice: Choice
    var date: Date { money.date }
}

struct ChosenProvider<Choice: WidgetConfigurationIntent>: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> ChosenEntry<Choice> { ChosenEntry(money: .placeholder, choice: Choice()) }
    func snapshot(for choice: Choice, in context: Context) async -> ChosenEntry<Choice> { ChosenEntry(money: .now(in: context), choice: choice) }

    func timeline(for choice: Choice, in context: Context) async -> Timeline<ChosenEntry<Choice>> {
        let timeline = MoneyEntry.timeline(turn: .month)
        return Timeline(entries: timeline.entries.map { ChosenEntry(money: $0, choice: choice) }, policy: timeline.policy)
    }
}
