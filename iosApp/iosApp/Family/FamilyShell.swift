import MonetaCompose
import SwiftUI

extension View {
    /// The first start, joining by a link, the forms, the invitation and «Нужна новая версия» over the whole app.
    func familyShell() -> some View { modifier(FamilyShell()) }
}

private struct FamilyShell: ViewModifier {
    @Environment(Family.self) private var family

    func body(content: Content) -> some View {
        @Bindable var family = family
        content
            .overlay { cover }
            .sheet(isPresented: $family.showsSync) { NavigationStack { SyncScreen().toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { family.showsSync = false } } } }.familyForms(when: true) }
            .familyForms(when: !family.showsSync)
            .onOpenURL { url in _ = family.screens.openLink(url: url.absoluteString) }
    }

    @ViewBuilder private var cover: some View {
        if let state = family.state {
            if state.place == .outdated { OutdatedCover() } else if state.firstStart { FirstStart() }
        }
    }
}

extension View {
    /// The sheets of the family stand over the topmost screen: a sheet cannot open over another from below.
    fileprivate func familyForms(when active: Bool) -> some View { modifier(FamilyForms(active: active)) }
}

private struct FamilyForms: ViewModifier {
    let active: Bool
    @Environment(Family.self) private var family

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: shown { $0.joinOpen || $0.createOpen } close: { family.screens.closeForm() }) { FormSheet() }
            .sheet(isPresented: shown { $0.invite != nil } close: { family.screens.dismissInvite() }) { InviteSheet() }
            .alert(family.state?.error ?? "", isPresented: shown { $0.error != nil } close: { family.screens.clearError() }) {}
    }

    private func shown(_ of: @escaping (SyncIosFamilyState) -> Bool, close: @escaping () -> Void) -> Binding<Bool> {
        Binding { active && (family.state.map(of) ?? false) } set: { if !$0 { close() } }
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
    @State private var form: SyncIosFamilyScreen?
    @State private var create = false
    @State private var confirming = false

    var body: some View {
        let busy = family.state?.busy ?? false
        NavigationStack {
            Group {
                if busy { loading } else if let form { ComposeScroll(controller: form.controller, link: form.link).ignoresSafeArea() }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { Color(.systemGroupedBackground).ignoresSafeArea() }
            .navigationTitle(create ? "Создать семью" : "Вступить в семью")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !busy {
                    ToolbarItem(placement: .cancellationAction) { CloseButton { family.screens.closeForm() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(create ? "Создать" : "Вступить", systemImage: "checkmark", role: .confirm) { if create { family.screens.submit() } else { confirming = true } }
                            .disabled(!(family.state?.canSubmit ?? false))
                            .confirmationDialog("Данные на телефоне заменятся данными семьи", isPresented: $confirming, titleVisibility: .visible) {
                                Button("Вступить", role: .destructive) { family.screens.submit() }
                                Button("Отмена", role: .cancel) {}
                            }
                    }
                }
            }
        }
        .interactiveDismissDisabled(busy)
        .onAppear {
            create = family.state?.createOpen ?? false
            form = form ?? family.screens.form()
        }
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

/// «Синхронизация»: for a stack of any section.
struct SyncScreen: View {
    @Environment(Family.self) private var family
    @State private var screen: SyncIosFamilyScreen?

    var body: some View {
        @Bindable var family = family
        Group {
            if let screen { ComposeScroll(controller: screen.controller, link: screen.link).ignoresSafeArea() }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Синхронизация")
        .toolbar {
            if family.state?.place == .inside {
                ToolbarItem { Button("Синхронизировать", systemImage: "arrow.clockwise") { family.screens.sync() }.tint(.primary).disabled(family.state?.busy ?? false) }
            }
        }
        .alert(family.question?.title ?? "", isPresented: Binding { family.question != nil } set: { if !$0 { family.question = nil } }, presenting: family.question) { question in
            Button(question.confirm, role: .destructive) { question.run() }
            Button("Отмена", role: .cancel) {}
        } message: { Text($0.text) }
        .onAppear { screen = screen ?? family.screens.syncScreen { family.question = $0 } }
    }
}

/// The red cloud of a bar: there is none while everything is in order.
struct SyncProblemItem: ToolbarContent {
    let family: Family
    @State private var asking = false

    var body: some ToolbarContent {
        if let problem = family.state?.problem {
            ToolbarItem {
                Button("Не синхронизировано", systemImage: "exclamationmark.icloud.fill") { asking = true }
                    .tint(.red)
                    .confirmationDialog(problem, isPresented: $asking, titleVisibility: .visible) {
                        if family.state?.place == .inside { Button("Повторить") { family.screens.sync() } }
                        Button("Открыть синхронизацию") { family.showsSync = true }
                        Button("Закрыть", role: .cancel) {}
                    }
            }
        }
    }
}

/// «Ещё» until its own section comes: only the family.
struct FamilyMore: View {
    @Environment(Family.self) private var family

    var body: some View {
        NavigationStack {
            List { NavigationLink { SyncScreen() } label: { Label("Синхронизация", systemImage: "person.2.fill") } }
                .navigationTitle("Ещё")
                .toolbar { SyncProblemItem(family: family) }
        }
    }
}
