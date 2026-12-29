import MonetaCompose
import SwiftUI
import UniformTypeIdentifiers

struct BackupView: View {
    let shell: Shell
    @StateObject private var kept: Kept<BackupModel>
    @Environment(\.dynamicTypeSize) private var textSize

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(BackupModel(shell: shell)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen(textSize.isAccessibilitySize ? "Копия" : "Резервная копия", model.host.screen)
            .plus { nil }
            .navigationBarBackButtonHidden(model.busy)
            .asks($model.question)
            .fileImporter(isPresented: $model.choosing, allowedContentTypes: model.saves ? [.folder] : [.item]) { model.chosen($0) }
    }
}

@Observable
private final class BackupModel {
    var question: PageQuestion?
    var choosing = false
    private(set) var saves = false
    private(set) var busy = false
    @ObservationIgnored private(set) var host: ScreenHost<BackupIosBackupScreen>!
    /// The right to a place outside the app lasts while it is in use.
    @ObservationIgnored private var place: URL? {
        didSet { oldValue?.stopAccessingSecurityScopedResource() }
    }
    @ObservationIgnored private weak var shell: Shell?

    init(shell: Shell) {
        self.shell = shell
        host = ScreenHost { MoreIos(moneta: shell.moneta).backup(navigator: Navigator(model: self)) }
    }

    deinit { place?.stopAccessingSecurityScopedResource() }

    private func choose(saves: Bool) {
        self.saves = saves
        choosing = true
    }

    func chosen(_ result: Result<URL, any Error>) {
        guard case .success(let url) = result else { return }
        place = url.startAccessingSecurityScopedResource() ? url : nil
        if saves { host.screen.save(folder: url.path) } else { host.screen.restore(file: url.path) }
    }

    private func show(busy: Bool) {
        self.busy = busy
        if !busy { place = nil }
    }

    private final class Navigator: BackupIosBackupNavigator {
        private weak var model: BackupModel?

        init(model: BackupModel) { self.model = model }

        func chooseFolder() { model?.choose(saves: true) }
        func chooseFile() { model?.choose(saves: false) }
        func ask(question: PageQuestion) { model?.question = question }
        func showMessage(text: String) { model?.shell?.message = text }
        func showBusy(busy: Bool) { model?.show(busy: busy) }
    }
}
