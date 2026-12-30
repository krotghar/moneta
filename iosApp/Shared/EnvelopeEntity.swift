import AppIntents

/// An envelope to choose in the settings of a widget.
struct EnvelopeEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Конверт"
    static let defaultQuery = EnvelopeQuery()

    let id: String
    let name: String
    var group: String?
    var symbol: String?

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: group.map { "\($0)" }, image: symbol.map { .init(data: MtFont.image($0).pngData() ?? Data(), isTemplate: true) })
    }
}

struct EnvelopeQuery: EntityStringQuery {
    func entities(for ids: [String]) async throws -> [EnvelopeEntity] {
        let snapshot = Snapshot.read()
        // A chosen envelope that is gone stays chosen: another one in its place would be taken for it.
        return ids.map { id in snapshot?.envelope(id).map(EnvelopeEntity.init) ?? EnvelopeEntity(id: id, name: "Нет такого конверта") }
    }

    func suggestedEntities() async throws -> [EnvelopeEntity] { all() }

    func entities(matching text: String) async throws -> [EnvelopeEntity] {
        all().filter { $0.name.localizedCaseInsensitiveContains(text) || $0.group?.localizedCaseInsensitiveContains(text) ?? false }
    }

    private func all() -> [EnvelopeEntity] { Snapshot.read()?.envelopes.map(EnvelopeEntity.init) ?? [] }
}

private extension EnvelopeEntity {
    init(_ envelope: Snapshot.Envelope) { self.init(id: envelope.id, name: envelope.name, group: envelope.group, symbol: envelope.symbol) }
}
