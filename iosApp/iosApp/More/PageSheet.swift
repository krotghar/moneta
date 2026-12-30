import MonetaCompose
import Observation
import SwiftUI

typealias PageQuestion = DesignsystemIosPageQuestion

/// What the native part of a sheet knows of its page.
@Observable
final class PageModel {
    var bar: DesignsystemIosPageBar?
    var date: PageDate?
    var question: PageQuestion?
    var message: String?
    var leaving = false
    private(set) var closed = false

    func close() { closed = true }
}

struct PageDate: Identifiable {
    let id = UUID()
    let request: DesignsystemIosPageDate
}

/// Kotlin keeps the host and the sheet keeps the page, so the model is held weakly here.
private final class PageHostLink: DesignsystemIosPageHost {
    private weak var model: PageModel?

    init(_ model: PageModel) { self.model = model }

    func showPageBar(bar: DesignsystemIosPageBar) { model?.bar = bar }
    func showMessage(text: String) { model?.message = text }
    func ask(question: PageQuestion) { model?.question = question }
    func openPageDate(request: DesignsystemIosPageDate) { model?.date = PageDate(request: request) }
    func close() { model?.close() }
}

/// Keeps a page and its model as long as the sheet lives.
final class PageKeeper<Page: DesignsystemIosFormPage>: ObservableObject {
    let model = PageModel()
    let page: Page

    init(_ make: (any DesignsystemIosPageHost) -> Page) { page = make(PageHostLink(model)) }

    deinit { page.dispose() }
}

/// A page in a sheet: ✕ on the left, ✓ on the right, a question before typed text is lost.
struct PageSheet<Page: DesignsystemIosFormPage>: View {
    @StateObject private var kept: PageKeeper<Page>
    private let search: ((Page, String) -> Void)?
    private let onMessageLeft: (String) -> Void

    /// `search` — the page has a native search field. `onMessageLeft` — what a closed page had to say is said outside.
    init(search: ((Page, String) -> Void)? = nil, onMessageLeft: @escaping (String) -> Void = { _ in }, _ make: @escaping (any DesignsystemIosPageHost) -> Page) {
        self.search = search
        self.onMessageLeft = onMessageLeft
        _kept = StateObject(wrappedValue: PageKeeper(make))
    }

    var body: some View { PageView(model: kept.model, page: kept.page, search: search.map { search in { search(kept.page, $0) } }, onMessageLeft: onMessageLeft) }
}

private struct PageView: View {
    @Bindable var model: PageModel
    let page: DesignsystemIosFormPage
    let search: ((String) -> Void)?
    let onMessageLeft: (String) -> Void
    @State private var text = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            content
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Закрыть", icon: "close") { if model.bar?.edited ?? false { model.leaving = true } else { model.close() } }
                            .tint(.primary)
                            .disabled(model.bar?.saving ?? false)
                            .asksToLeave(isPresented: $model.leaving, discard: model.close)
                    }
                    if !(model.bar?.readOnly ?? false) {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Сохранить", icon: "check", role: .confirm, action: page.save)
                                .disabled(!(model.bar?.canSave ?? false) || model.bar?.saving ?? false)
                        }
                    }
                }
        }
        .presentationBackground(Color(.systemGroupedBackground))
        .interactiveDismissDisabled(model.bar.map { $0.edited || $0.saving } ?? false)
        .sheet(item: $model.date) { date in
            DateSheet(title: date.request.title, day: day(date.request.day), last: date.request.last.map(day)) { year, month, day in
                _ = date.request.onPick(String(format: "%04d-%02d-%02d", Int(year), Int(month), Int(day)))
            }
        }
        .asks($model.question)
        .alert(model.message ?? "", isPresented: Binding { model.message != nil && !model.closed } set: { if !$0 { model.message = nil } }) {}
        .onChange(of: model.closed) { dismiss() }
        .onDisappear { if model.closed, let message = model.message { onMessageLeft(message) } }
    }

    @ViewBuilder private var content: some View {
        // The scroll makes room for the keyboard itself: without this the corners of the keyboard show white.
        let screen = ComposeScreen(model.bar?.title ?? "", page).ignoresSafeArea(.keyboard)
        if let search {
            screen.searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always), prompt: "Найти").onChange(of: text) { search(text) }
        } else { screen }
    }

    private func day(_ iso: String) -> OperationsIosDay {
        let parts = iso.split(separator: "-").compactMap { Int32($0) }
        return OperationsIosDay(year: parts[0], month: parts[1], day: parts[2])
    }
}

extension View {
    /// A question of Kotlin with its answer and the way back.
    func asks(_ question: Binding<PageQuestion?>) -> some View {
        alert(question.wrappedValue?.title ?? "", isPresented: Binding { question.wrappedValue != nil } set: { if !$0 { question.wrappedValue = nil } }, presenting: question.wrappedValue) { asked in
            // «Остаться» is the main one of its question, as the board has it.
            if asked.cancelTitle == LeaveQuestion.stay {
                Button(asked.cancelTitle) { asked.cancel() }.keyboardShortcut(.defaultAction)
                Button(asked.confirm) { asked.run() }
            } else {
                Button(asked.confirm, role: asked.destructive ? .destructive : nil) { asked.run() }
                Button(asked.cancelTitle, role: .cancel) { asked.cancel() }
            }
        } message: { if let text = $0.text { Text(text) } }
    }
}
