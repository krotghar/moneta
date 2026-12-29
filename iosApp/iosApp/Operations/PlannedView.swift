import MonetaCompose
import SwiftUI

/// The short sheet of a planned payment, as high as what is in it.
struct PlannedView: View {
    let shell: Shell
    let payment: DesignsystemIosPlanned
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var height: CGFloat = 420

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    Text(payment.amount)
                        .font(.system(.largeTitle, weight: .semibold))
                        .monospacedDigit()
                        .lineLimit(1)
                        .minimumScaleFactor(0.4)
                        .accessibilityLabel(payment.spokenAmount)
                    rows
                    buttons
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 + 76 }
            }
            .scrollBounceBehavior(.basedOnSize)
            .navigationTitle(payment.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary)
                }
            }
        }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
    }

    private var rows: some View {
        VStack(spacing: 0) {
            ForEach(Array(payment.lines.enumerated()), id: \.offset) { index, line in
                row(line.label, line.value, late: line.late, last: index == payment.lines.count - 1 && payment.repeats == nil)
            }
            if let repeats = payment.repeats {
                Button { act { shell.openRule(payment.ruleId) } } label: {
                    HStack(spacing: 0) {
                        row("Повтор", repeats, late: false, last: true)
                        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(.tertiary).padding(.trailing, 16)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
            }
        }
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 26))
    }

    private func row(_ title: String, _ value: String, late: Bool, last: Bool) -> some View {
        let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: 12))
        return layout {
            Text(title)
            if !textSize.isAccessibilitySize { Spacer(minLength: 0) }
            Text(value)
                .foregroundStyle(late ? Color.overspent : Color.secondary)
                .multilineTextAlignment(textSize.isAccessibilitySize ? .leading : .trailing)
        }
        .frame(maxWidth: .infinity, minHeight: 36, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .overlay(alignment: .bottom) { if !last { Divider().padding(.horizontal, 16) } }
        .accessibilityElement(children: .combine)
    }

    private var buttons: some View {
        VStack(spacing: 6) {
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 10)) : AnyLayout(HStackLayout(spacing: 10))
            layout {
                Button { act { shell.operations.actions.skip(ruleId: payment.ruleId, date: payment.date) } } label: { wide("Пропустить") }.buttonStyle(.bordered)
                Button { act { shell.postOccurrence(rule: payment.ruleId, date: payment.date) } } label: { wide("Провести").foregroundStyle(Color(.systemBackground)) }.buttonStyle(.borderedProminent)
            }
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            Button { act { shell.open(shell.operations.planned(planned: payment)) } } label: {
                wide(payment.movable ? "Изменить" : "Изменить и провести").frame(minHeight: 44).contentShape(.rect)
            }
            .buttonStyle(.borderless)
        }
    }

    private func wide(_ title: String) -> some View { Text(title).fontWeight(.semibold).frame(maxWidth: .infinity) }

    private func act(_ action: @escaping () -> Void) {
        shell.afterPlanned = action
        dismiss()
    }
}
