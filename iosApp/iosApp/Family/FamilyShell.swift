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

    func body(content: Content) -> some View {
        content
            .overlay { cover }
            .modifier(FamilyForms())
            .onOpenURL { url in if !family.screens.openLink(url: url.absoluteString) { asked = AppLink(url) } }
            .onChange(of: AskedPlace.shared.link, initial: true) { _, link in
                guard let link else { return }
                AskedPlace.shared.link = nil
                asked = link
            }
            .onChange(of: phase) { _, phase in if phase == .active { Task { await shell.reminders.refresh() } } }
            .onChange(of: asked) { follow() }
            .onChange(of: family.state == nil) { follow() }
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
    @Environment(Family.self) private var family

    var body: some View { SignInView(family: family, kind: kind) }
}

private struct SignInView: View {
    let kind: SyncIosSignInKind
    @StateObject private var host: ScreenHost<IosScreen>
    @StateObject private var closing = Closing()
    @Environment(\.dismiss) private var dismiss

    init(family: Family, kind: SyncIosSignInKind) {
        self.kind = kind
        let closing = Closing()
        _closing = StateObject(wrappedValue: closing)
        _host = StateObject(wrappedValue: ScreenHost { family.screens.signIn(kind: kind) { closing.asked = true } })
    }

    var body: some View {
        NavigationStack {
            ComposeScreen(kind == .web ? "Войти в веб-версию" : "Подключить помощника", host.screen)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { dismiss() } } }
        }
        .onChange(of: closing.asked) { dismiss() }
    }
}

private final class Closing: ObservableObject {
    @Published var asked = false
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
