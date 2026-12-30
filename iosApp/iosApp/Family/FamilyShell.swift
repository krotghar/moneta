import MonetaCompose
import SwiftUI

extension View {
    /// The first start, joining by a link, the forms, the invitation and «Нужна новая версия» over the whole app.
    func familyShell() -> some View { modifier(FamilyShell()) }
}

private struct FamilyShell: ViewModifier {
    @Environment(Family.self) private var family
    @Environment(Shell.self) private var shell
    @Environment(\.scenePhase) private var phase
    /// A place asked for before the state of the family is known.
    @State private var asked: AppLink?
    /// The code of a link of the web version, before that too.
    @State private var webCode: String?
    @State private var webSignIn: WebCode?

    func body(content: Content) -> some View {
        content
            .overlay { cover }
            .modifier(FamilyForms())
            .sheet(item: $webSignIn) { SignInSheet(kind: .web, code: $0.code) }
            .onOpenURL { url in
                if let code = family.screens.webLoginCode(text: url.absoluteString) {
                    webCode = code
                } else if !family.screens.openLink(url: url.absoluteString) { asked = AppLink(url) }
            }
            .onChange(of: AskedPlace.shared.link, initial: true) { _, link in
                guard let link else { return }
                AskedPlace.shared.link = nil
                asked = link
            }
            .onChange(of: phase) { _, phase in if phase == .active { Task { await shell.reminders.refresh() } } }
            .onChange(of: asked) { follow() }
            .onChange(of: webCode) { signIn() }
            .onChange(of: family.state == nil) {
                follow()
                signIn()
            }
    }

    /// The link only fills the code in; the sheet asks. Without a family it says why not.
    private func signIn() {
        guard let code = webCode, let state = family.state else { return }
        webCode = nil
        if state.place == .outdated { return }
        if let open = family.webSignIn { return open.code = code }
        // Over a sheet with something typed it comes once that one is closed.
        if state.joinOpen || state.createOpen { webSignIn = WebCode(code: code) } else { shell.clear { _ in webSignIn = WebCode(code: code) } }
    }

    /// A place in the app; under a cover there is none to open.
    private func follow() {
        guard let link = asked, let state = family.state else { return }
        asked = nil
        if state.place != .outdated, !state.firstStart { shell.follow(link) }
    }

    @ViewBuilder private var cover: some View {
        if let state = family.state {
            if state.place == .outdated { OutdatedCover() } else if state.firstStart { FirstStart() }
        }
    }
}

private struct WebCode: Identifiable {
    let id = UUID()
    let code: String
}

private struct FamilyForms: ViewModifier {
    @Environment(Family.self) private var family

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: shown { $0.joinOpen || $0.createOpen } close: { family.screens.closeForm() }) { FormSheet() }
            .sheet(isPresented: shown { $0.invite != nil } close: { family.screens.dismissInvite() }) { InviteSheet() }
            .alert(family.state?.error ?? "", isPresented: shown { $0.error != nil } close: { family.screens.clearError() }) {}
    }

    private func shown(_ of: @escaping (SyncIosFamilyState) -> Bool, close: @escaping () -> Void) -> Binding<Bool> {
        Binding { family.state.map(of) ?? false } set: { if !$0 { close() } }
    }
}

struct CloseButton: View {
    let action: () -> Void
    var body: some View { Button("Закрыть", systemImage: "xmark", action: action).tint(.primary) }
}

private struct FirstStart: View {
    @Environment(Family.self) private var family

    var body: some View {
        VStack(spacing: 10) {
            Spacer()
            Text("moneta.").font(.largeTitle.bold())
            Spacer()
            Button { family.screens.openJoin() } label: { Text("Вступить в семью").frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent)
            Button { family.screens.openCreate() } label: { Text("Создать семью").frame(maxWidth: .infinity) }.buttonStyle(.bordered)
            Button { family.screens.startAlone() } label: { Text("Начать без синхронизации").frame(maxWidth: .infinity) }.buttonStyle(.borderless)
        }
        .controlSize(.extraLarge)
        .buttonBorderShape(.capsule)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }
}

private struct OutdatedCover: View {
    var body: some View {
        ContentUnavailableView("Нужна новая версия", systemImage: "arrow.down.circle.fill", description: Text("Записанное сохранено на телефоне."))
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color(.systemGroupedBackground))
    }
}

/// Joining and creating: the same sheet, the fields are Compose.
private struct FormSheet: View {
    @Environment(Family.self) private var family
    @State private var form: IosScreen?
    @State private var create = false
    @State private var confirming = false

    var body: some View {
        let busy = family.state?.busy ?? false
        NavigationStack {
            Group {
                if busy { loading } else if let form { ComposeScreen(create ? "Создать семью" : "Вступить в семью", form) }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { Color(.systemGroupedBackground).ignoresSafeArea() }
            .navigationTitle(create ? "Создать семью" : "Вступить в семью")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !busy {
                    ToolbarItem(placement: .cancellationAction) { CloseButton { family.screens.closeForm() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(create ? "Создать" : "Вступить", systemImage: "checkmark", role: .confirm) { if create { family.screens.submit(create: true) } else { confirming = true } }
                            .disabled(!(family.state?.canSubmit ?? false))
                            .confirmationDialog("Данные на телефоне заменятся данными семьи", isPresented: $confirming, titleVisibility: .visible) {
                                Button("Вступить", role: .destructive) { family.screens.submit(create: false) }
                                Button("Отмена", role: .cancel) {}
                            }
                    }
                }
            }
        }
        .interactiveDismissDisabled(busy)
        .onAppear {
            follow()
            form = form ?? family.screens.form()
        }
        // An invitation link turns the open form of creating into joining.
        .onChange(of: family.state?.createOpen) { follow() }
        .onDisappear { form?.dispose() }
    }

    /// The title stays while the sheet goes away with neither form open.
    private func follow() {
        if let state = family.state, state.createOpen || state.joinOpen { create = state.createOpen }
    }

    private var loading: some View {
        VStack(spacing: 14) {
            ProgressView().controlSize(.large)
            Text(create ? "Отправляются данные" : "Загружаются данные семьи").font(.title3.weight(.semibold))
            if let received = family.state?.received, received > 0 { Text("\(received)").monospacedDigit().foregroundStyle(.secondary) }
        }
    }
}

private struct InviteSheet: View {
    @Environment(Family.self) private var family
    @State private var copied = false

    var body: some View {
        NavigationStack {
            if let invite = family.state?.invite {
                VStack(spacing: 12) {
                    Text(invite.code).font(.largeTitle.monospaced().bold()).minimumScaleFactor(0.5).lineLimit(1).textSelection(.enabled)
                    Text(invite.expires).foregroundStyle(.secondary)
                    Spacer()
                    Button { UIPasteboard.general.string = invite.code; copied = true } label: { Text(copied ? "Скопировано" : "Скопировать").frame(maxWidth: .infinity) }.buttonStyle(.bordered)
                    ShareLink(item: invite.shareText) { Text("Поделиться").frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent)
                }
                .controlSize(.extraLarge)
                .buttonBorderShape(.capsule)
                .padding(24)
                .navigationTitle("Приглашение")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { family.screens.dismissInvite() } } }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// «Войти в веб-версию» and «Подключить Claude или Gemini»: `.sheet(item: $signIn) { SignInSheet(kind: $0.kind) }`.
struct SignInSheet: View {
    let kind: SyncIosSignInKind
    /// From a link of the web version.
    var code: String?
    @Environment(Family.self) private var family

    var body: some View { SignInView(family: family, kind: kind, code: code) }
}

private struct SignInView: View {
    let family: Family
    let kind: SyncIosSignInKind
    @StateObject private var host: ScreenHost<SyncIosSignIn>
    @StateObject private var wishes: SignInWishes
    @State private var scans = false
    @State private var noCamera = false
    @State private var scanFailed = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    init(family: Family, kind: SyncIosSignInKind, code: String?) {
        self.family = family
        self.kind = kind
        let wishes = SignInWishes()
        _wishes = StateObject(wrappedValue: wishes)
        _host = StateObject(wrappedValue: ScreenHost {
            let scan = kind == .web && CodeScanner.isSupported ? { wishes.scan += 1 } : nil
            let screen = family.screens.signIn(kind: kind, onScan: scan) { wishes.close = true }
            if let code { screen.offer(code: code) }
            return screen
        })
    }

    var body: some View {
        NavigationStack {
            ComposeScreen(kind == .web ? "Войти в веб-версию" : "Подключить помощника", host.screen)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { dismiss() } } }
        }
        .onChange(of: wishes.close) { dismiss() }
        .onChange(of: wishes.scan) { Task { if await CodeScanner.allowed() { scans = true } else { noCamera = true } } }
        .onChange(of: wishes.code) { _, code in
            guard let code else { return }
            wishes.code = nil
            scans = false
            host.screen.offer(code: code)
        }
        .sheet(isPresented: $scans, onDismiss: { if scanFailed { (scanFailed, noCamera) = (false, true) } }) {
            ScanSheet(code: family.screens.webLoginCode) { host.screen.offer(code: $0) } onFailure: { scanFailed = true }
        }
        .alert("Нет доступа к камере", isPresented: $noCamera) {
            Button("Настройки") { if let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) } }
            Button("Закрыть", role: .cancel) {}
        }
        .onAppear { if kind == .web { family.webSignIn = wishes } }
        .onDisappear { if family.webSignIn === wishes { family.webSignIn = nil } }
    }
}

/// What the buttons of the Compose content, and a link, ask of the open sheet.
final class SignInWishes: ObservableObject {
    @Published var code: String?
    @Published var close = false
    @Published var scan = 0
}

/// «Синхронизация», for `Place.sync`.
struct SyncScreen: View {
    @Environment(Family.self) private var family
    var body: some View { SyncView(family: family) }
}

private struct SyncView: View {
    let family: Family
    @StateObject private var host: ScreenHost<IosScreen>

    init(family: Family) {
        self.family = family
        _host = StateObject(wrappedValue: ScreenHost { family.screens.syncScreen { family.question = $0 } })
    }

    var body: some View {
        ComposeScreen("Синхронизация", host.screen)
            .plus { nil }
            .toolbar {
                if family.state?.place == .inside {
                    ToolbarItem { Button("Синхронизировать", systemImage: "arrow.clockwise") { family.screens.sync() }.tint(.primary).disabled(family.state?.busy ?? false) }
                }
            }
            .alert(family.question?.title ?? "", isPresented: Binding { family.question != nil } set: { if !$0 { family.question = nil } }, presenting: family.question) { question in
                Button(question.confirm, role: .destructive) { question.run() }
                Button("Отмена", role: .cancel) {}
            } message: { Text($0.text) }
    }
}

/// The red cloud of a bar: there is none while everything is in order.
struct SyncProblemItem: ToolbarContent {
    let family: Family
    let shell: Shell
    @State private var asking = false

    var body: some ToolbarContent {
        if let problem = family.state?.problem {
            ToolbarItem {
                Button("Не синхронизировано", systemImage: "exclamationmark.icloud.fill") { asking = true }
                    .tint(.red)
                    .confirmationDialog(problem, isPresented: $asking, titleVisibility: .visible) {
                        if family.state?.place == .inside { Button("Повторить") { family.screens.sync() } }
                        Button("Открыть синхронизацию") { shell.show(.sync) }
                        Button("Закрыть", role: .cancel) {}
                    }
            }
        }
    }
}
