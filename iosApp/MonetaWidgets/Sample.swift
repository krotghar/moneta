import Foundation

extension Snapshot {
    /// Invented numbers for the gallery of the widgets while the app has none.
    static let sample: Snapshot = {
        let left = [("1", "64\u{202F}200\u{A0}֏", false, 0.6), ("2", "−3\u{202F}400\u{A0}֏", true, 0), ("3", "18\u{202F}000\u{A0}֏", false, 0.45), ("4", "25\u{202F}000\u{A0}֏", false, 1)]
        let envelopes = [("1", "Продукты", "cart.fill", 0x2B8A4B, 0x62D186), ("2", "Кафе", "cup.and.saucer.fill", 0x2B8A4B, 0x62D186), ("3", "Бензин", "fuelpump.fill", 0x966300, 0xF2BE4B), ("4", "Подарки", "gift.fill", 0xCF4570, 0xFF8CAB)]
        let object: [String: Any] = [
            "days": [["from": 0, "month": 0, "pace": ["days": "18 из 31 дня", "left": "161\u{202F}400\u{A0}֏", "perDay": "≈ 12\u{202F}400\u{A0}֏ в день", "share": "61 % денег за 58 % месяца", "spent": 0.61, "elapsed": 0.58, "over": false, "spoken": "Темп месяца"]]],
            "until": Date.distantFuture.timeIntervalSince1970,
            "months": [["free": "84\u{202F}500\u{A0}֏", "lacking": false, "overspent": "3\u{202F}400\u{A0}֏", "spoken": "Свободно",
                        "left": Dictionary(uniqueKeysWithValues: left.map { ($0.0, ["amount": $0.1, "over": $0.2, "level": $0.3, "spoken": ""] as [String: Any]) })]],
            "envelopes": envelopes.map { ["id": $0.0, "name": $0.1, "symbol": $0.2, "light": $0.3, "dark": $0.4] as [String: Any] },
            "favorites": envelopes.map(\.0),
            "accounts": [["id": "1", "name": "Карта", "symbol": "creditcard.fill", "balance": "246\u{202F}800\u{A0}֏", "hidden": "•••\u{A0}֏", "negative": false, "spoken": ""],
                         ["id": "2", "name": "Наличные", "symbol": "banknote.fill", "balance": "38\u{202F}500\u{A0}֏", "hidden": "•••\u{A0}֏", "negative": false, "spoken": ""],
                         ["id": "3", "name": "Карта USD", "symbol": "creditcard.fill", "balance": "640,25\u{A0}$", "hidden": "•••\u{A0}$", "negative": false, "spoken": ""],
                         ["id": "4", "name": "Вклад", "symbol": "building.columns.fill", "balance": "1\u{202F}200\u{202F}000\u{A0}֏", "hidden": "•••\u{A0}֏", "negative": false, "spoken": ""]],
        ]
        return try! JSONDecoder().decode(Snapshot.self, from: JSONSerialization.data(withJSONObject: object))
    }()
}
