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
                    VStack(alignment: .leading, spacing: 10) {
                        head
                        Text(payment.amount)
                            .font(.system(.title, weight: .semibold))
                            .foregroundStyle(Color.planned)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.4)
                            .accessibilityLabel(payment.spokenAmount)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    rows
                    buttons
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 + 76 }
            }
            .scrollBounceBehavior(.basedOnSize)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Закрыть", icon: "close") { dismiss() }.tint(.primary)
                }
            }
        }
        .presentationDetents([.height(height)])
        .presentationBackground(Color(.systemGroupedBackground))
        .presentationDragIndicator(.visible)
    }

    private var head: some View {
        HStack(spacing: 12) {
            if !textSize.isAccessibilitySize {
                Image(mt: payment.icon, size: 24)
                    .foregroundStyle(Color.planned)
                    .frame(width: 40, height: 40)
                    .background(Color.planned.opacity(0.14), in: .circle)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(payment.title).font(.headline)
                badge
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var badge: some View {
        HStack(spacing: 2) {
            Image(mt: "event_repeat", size: 14).accessibilityHidden(true)
            Text(payment.badge).font(.caption.weight(.medium))
        }
        .padding(.leading, 6)
        .padding(.trailing, 8)
        .padding(.vertical, 2)
        .foregroundStyle(payment.late ? Color.onOverContainer : Color.onPlannedContainer)
        .background(payment.late ? Color.overContainer : Color.plannedContainer, in: .rect(cornerRadius: 10))
    }

    private var rows: some View {
        VStack(spacing: 0) {
            ForEach(Array(payment.lines.enumerated()), id: \.offset) { index, line in
                row(line.label, line.value, last: index == payment.lines.count - 1 && payment.repeats == nil)
            }
            if let repeats = payment.repeats {
                Button { act { shell.openRule(payment.ruleId) } } label: {
                    HStack(spacing: 0) {
                        row("Правило", repeats, last: true)
                        Image(mt: "chevron_right", size: 20).foregroundStyle(.tertiary).padding(.trailing, 16)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
            }
        }
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 26))
    }

    private func row(_ title: String, _ value: String, last: Bool) -> some View {
        let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: 12))
        return layout {
            Text(title)
            if !textSize.isAccessibilitySize { Spacer(minLength: 0) }
            Text(value)
                .foregroundStyle(Color.secondary)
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
                Button { act { shell.postOccurrence(rule: payment.ruleId, date: payment.date) } } label: { wide("Провести").foregroundStyle(Color.onPlanned) }.buttonStyle(.borderedProminent).tint(Color.planned)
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
