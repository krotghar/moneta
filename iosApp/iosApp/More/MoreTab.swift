import MonetaCompose
import SwiftUI

/// The root of «Ещё», inside the stack of its tab.
struct MoreTab: View {
    @Environment(Shell.self) private var shell

    var body: some View { SectionsView(shell: shell) }
}

/// The screens opened from «Ещё» only.
enum MorePlace: Hashable {
    case backup, rate(String)
}

private struct SectionsView: View {
    let shell: Shell
    @StateObject private var kept: Kept<SectionsModel>
    @Environment(Family.self) private var family
    @Environment(\.openURL) private var openURL

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(SectionsModel(shell: shell)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen("Ещё", model.host.screen)
            .onChange(of: family.state?.place == .inside, initial: true) { _, inside in model.host.screen.showFamily(inside: inside) }
            .onChange(of: shell.reminders.access, initial: true) { _, access in
                if let access { model.host.screen.showNotifications(allowed: access == .notAsked ? nil : KotlinBoolean(bool: access == .allowed)) }
            }
            .onChange(of: model.link) { _, link in
                guard let link else { return }
                openURL(link)
                model.link = nil
            }
            .plus { nil }
            .asks($model.question)
            .sheet(item: $model.signIn) { SignInSheet(kind: $0) }
            .sheet(isPresented: $model.calculates) { CalculatorSheet(shell: shell) }
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .categories: CategoriesView(shell: shell)
                case .payees: PayeesView(shell: shell)
                case .rates: RatesView(shell: shell)
                default: SyncScreen()
                }
            }
            .navigationDestination(for: MorePlace.self) { place in
                switch place {
                case .backup: BackupView(shell: shell)
                case .rate(let currency): RateView(shell: shell, currency: currency)
                }
            }
    }
}

@Observable
private final class SectionsModel {
    var question: PageQuestion?
    var signIn: SyncIosSignInKind?
    var calculates = false
    var link: URL?
    @ObservationIgnored private(set) var host: ScreenHost<BackupIosMoreScreen>!

    init(shell: Shell) {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        host = ScreenHost { MoreIos(moneta: shell.moneta).sections(version: version, navigator: Navigator(shell: shell, model: self)) }
    }

    private final class Navigator: BackupIosMoreNavigator {
        private weak var shell: Shell?
        private weak var model: SectionsModel?

        init(shell: Shell, model: SectionsModel) {
            self.shell = shell
            self.model = model
        }

        func open(place: BackupIosMorePlace) {
            switch place {
            case .categories: shell?.push(Place.categories)
            case .recurring: shell?.show(.recurring)
            case .payees: shell?.push(Place.payees)
            case .calculator: model?.calculates = true
            case .rates: shell?.push(Place.rates)
            case .sync: shell?.push(Place.sync)
            case .signinweb: model?.signIn = .web
            case .signinassistant: model?.signIn = .assistant
            case .backup: shell?.push(MorePlace.backup)
            default: break
            }
        }

        func openUrl(url: String) { model?.link = URL(string: url) }
        func ask(question: PageQuestion) { model?.question = question }
        func allowNotifications() { shell?.reminders.turnedOn() }
    }
}

extension SyncIosSignInKind: @retroactive Identifiable {
    public var id: String { name }
}
