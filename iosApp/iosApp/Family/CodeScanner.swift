import AVFoundation
import SwiftUI
import VisionKit

/// The camera that looks for the QR of the web version. Nothing is kept of what it sees, and another QR gets no answer.
struct ScanSheet: View {
    /// The code in the text of a QR; `nil` — the QR is not ours.
    let code: (String) -> String?
    let onCode: (String) -> Void
    let onFailure: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            CodeScanner(code: code) {
                onCode($0)
                dismiss()
            } onFailure: {
                onFailure()
                dismiss()
            }
            .ignoresSafeArea()
            .navigationTitle("QR-код веб-версии")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { dismiss() } } }
        }
    }
}

struct CodeScanner: UIViewControllerRepresentable {
    let code: (String) -> String?
    let onCode: (String) -> Void
    let onFailure: () -> Void

    static var isSupported: Bool { DataScannerViewController.isSupported }

    /// Asks for the camera at the first time.
    static func allowed() async -> Bool {
        await AVCaptureDevice.requestAccess(for: .video) && DataScannerViewController.isAvailable
    }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], recognizesMultipleItems: true, isHighlightingEnabled: false)
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) { context.coordinator.start(scanner) }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        coordinator.done = true
        scanner.stopScanning()
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    @MainActor
    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let parent: CodeScanner
        /// One QR is seen many times: the first is enough.
        var done = false

        init(_ parent: CodeScanner) { self.parent = parent }

        func start(_ scanner: DataScannerViewController) {
            if done || scanner.isScanning { return }
            do { try scanner.startScanning() } catch { fail() }
        }

        func dataScanner(_ scanner: DataScannerViewController, didAdd added: [RecognizedItem], allItems: [RecognizedItem]) { look(at: added, scanner) }

        func dataScanner(_ scanner: DataScannerViewController, didUpdate updated: [RecognizedItem], allItems: [RecognizedItem]) { look(at: updated, scanner) }

        func dataScanner(_ scanner: DataScannerViewController, becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) { fail() }

        private func look(at items: [RecognizedItem], _ scanner: DataScannerViewController) {
            for case .barcode(let barcode) in items where !done {
                guard let code = barcode.payloadStringValue.flatMap(parent.code) else { continue }
                done = true
                scanner.stopScanning()
                UINotificationFeedbackGenerator().notificationOccurred(.success)
                parent.onCode(code)
            }
        }

        /// Not in the middle of an update of the view.
        private func fail() {
            if done { return }
            done = true
            DispatchQueue.main.async { self.parent.onFailure() }
        }
    }
}
