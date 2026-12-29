#if BENCH
import MonetaCompose
import os
import SwiftUI
import UIKit

/// Measurements of the probe: built only with the BENCH condition, started by a launch argument.
@MainActor
enum Bench {
    private static let log = Logger(subsystem: "app.moneta", category: "bench")

    static func run(_ shell: Shell) async {
        let arguments = ProcessInfo.processInfo.arguments
        if arguments.contains("-trace") { traceKeys(shell) }
        guard arguments.contains("-scroll") else { return }
        try? await Task.sleep(for: .seconds(4))
        guard let scroll = feedScroll() else { return log.error("no scroll view") }
        for (name, speed) in [("slow", 1200.0), ("fast", 5000.0), ("slow", 1200.0), ("fast", 5000.0)] {
            scroll.setContentOffset(CGPoint(x: 0, y: -scroll.adjustedContentInset.top), animated: false)
            try? await Task.sleep(for: .seconds(1))
            let frames = await FrameMeter(scroll: scroll, speed: speed).measure(seconds: 5)
            report(name, frames)
        }
        for _ in 0..<10 {
            let start = CACurrentMediaTime()
            shell.newOperation()
            while presented() == nil { try? await Task.sleep(for: .milliseconds(1)) }
            let built = CACurrentMediaTime()
            await nextFrame()
            log.notice("sheet presented \(Int((built - start) * 1000), privacy: .public) ms")
            try? await Task.sleep(for: .seconds(1))
            shell.entry = nil
            try? await Task.sleep(for: .seconds(1))
        }
        log.notice("done")
    }

    /// From the touch-up of a key to the frame with the new amount.
    private static func traceKeys(_ shell: Shell) {
        var pressed: CFTimeInterval?
        shell.moneta.trace { event in
            if event.hasPrefix("key") { pressed = CACurrentMediaTime() }
            guard event.hasPrefix("amount"), let start = pressed else { return }
            pressed = nil
            let composed = CACurrentMediaTime()
            Task {
                await nextFrame()
                log.notice("key composed \((composed - start) * 1000, format: .fixed(precision: 1), privacy: .public) ms, next frame \((CACurrentMediaTime() - start) * 1000, format: .fixed(precision: 1), privacy: .public) ms")
            }
        }
    }

    private static func report(_ name: String, _ frames: [Double]) {
        let sorted = frames.sorted()
        let late = frames.filter { $0 > 1.5 / 60 }.count
        func ms(_ part: Double) -> String { String(format: "%.1f", sorted[Int(Double(sorted.count - 1) * part)] * 1000) }
        log.notice("scroll \(name, privacy: .public): \(frames.count, privacy: .public) frames, median \(ms(0.5), privacy: .public), p95 \(ms(0.95), privacy: .public), p99 \(ms(0.99), privacy: .public), max \(ms(1), privacy: .public) ms, late \(late, privacy: .public)")
    }

    private static var window: UIWindow? {
        (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.keyWindow
    }

    private static func presented() -> UIViewController? { window?.rootViewController?.presentedViewController }

    private static func feedScroll() -> UIScrollView? {
        func find(_ view: UIView) -> UIScrollView? {
            if let scroll = view as? UIScrollView, scroll.delegate is ComposeScrollController { return scroll }
            return view.subviews.lazy.compactMap(find).first
        }
        return window.flatMap(find)
    }

    static func nextFrame() async {
        await withCheckedContinuation { done in FrameWait(done).start() }
    }
}

private final class FrameWait: NSObject {
    private var done: CheckedContinuation<Void, Never>?
    init(_ done: CheckedContinuation<Void, Never>) { self.done = done }
    func start() { CADisplayLink(target: self, selector: #selector(tick)).add(to: .main, forMode: .common) }
    @objc private func tick(_ link: CADisplayLink) {
        link.invalidate()
        done?.resume()
        done = nil
    }
}

/// Moves the list by the clock and writes down how far apart the frames of the main thread are.
private final class FrameMeter: NSObject {
    private let scroll: UIScrollView
    private let speed: Double
    private var frames: [Double] = []
    private var last: CFTimeInterval = 0
    private var end: CFTimeInterval = 0
    private var done: CheckedContinuation<[Double], Never>?

    init(scroll: UIScrollView, speed: Double) {
        self.scroll = scroll
        self.speed = speed
    }

    func measure(seconds: Double) async -> [Double] {
        await withCheckedContinuation { continuation in
            done = continuation
            end = CACurrentMediaTime() + seconds
            CADisplayLink(target: self, selector: #selector(tick)).add(to: .main, forMode: .common)
        }
    }

    @objc private func tick(_ link: CADisplayLink) {
        let now = CACurrentMediaTime()
        if last > 0 {
            frames.append(now - last)
            scroll.contentOffset.y += speed * (now - last)
        }
        last = now
        guard now > end else { return }
        link.invalidate()
        done?.resume(returning: frames)
        done = nil
    }
}
#endif
