import MonetaCompose
import SwiftUI

struct RootView: View {
    @State private var tab = "ops"
    @State private var sheet = false

    var body: some View {
        TabView(selection: $tab) {
            Tab("Операции", systemImage: "list.bullet", value: "ops") {
                NavigationStack {
                    ComposeScrollScreen(make: { StubScreensKt.stubFeed(link: $0) })
                        .ignoresSafeArea()
                        .navigationTitle("Операции")
                        .toolbar { Button("Поиск", systemImage: "magnifyingglass") {} }
                }
            }
            Tab("Счета", systemImage: "creditcard.fill", value: "accounts") { NavigationStack { List(0..<60) { Text("Счёт \($0)") }.navigationTitle("Счета") } }
            Tab("Бюджет", systemImage: "wallet.bifold.fill", value: "budget") { Text("Бюджет") }.badge(3)
            Tab("Аналитика", systemImage: "chart.bar.fill", value: "stats") { Text("Аналитика") }
            Tab("Ещё", systemImage: "ellipsis", value: "more") { Text("Ещё") }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory {
            HStack {
                Text("Свободно 42 000 ֏")
                Spacer()
                Button("Новая операция", systemImage: "plus") { sheet = true }.labelStyle(.iconOnly)
            }.padding(.horizontal)
        }
        .sheet(isPresented: $sheet) { Text("Ввод") }
    }
}
